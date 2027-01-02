package com.voxleaf.reader.tts

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.voxleaf.reader.BuildConfig
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline neural speech run through sherpa-onnx, from two bundled models:
 *
 * - A Piper/VITS LibriTTS model: English only, small and fast, the default narrator.
 * - Kokoro, much larger and slower but better to listen to. Which one depends on the store build:
 *   v1.1 reads English and Mandarin; v0.19 carries the Windows app's eleven English voices
 *   ([BuildConfig.WINDOWS_VOICES]) and cannot read Chinese.
 *
 * sherpa-onnx ships its own prebuilt native library and phonemizes internally via espeak-ng, so the
 * assets are just each model, its token table, and one shared espeak data directory. The two models
 * must share that directory: sherpa-onnx initializes espeak-ng once per process, and whichever
 * model loads first decides the data path for both.
 *
 * Each model loads on first use, so a reader who never picks Kokoro and never opens Chinese text
 * never pays its memory or the time to unpack it.
 */
@Singleton
class SherpaTtsEngine @Inject constructor(
    @ApplicationContext private val context: Context
) : TtsEngine {
    override val id: String get() = EngineId.OFFLINE.storageKey
    override val displayName: String get() = "Offline neural voice"
    override val requiresNetwork: Boolean get() = false

    private val runtimeDir = File(context.filesDir, "sherpa-runtime")
    private val legacyKokoroDir = File(runtimeDir, KOKORO_DIR)
    private val liveOutputDir = File(context.filesDir, "sherpa-playback")

    private val turns = SpeechTurns()
    private val cache = SpeechCache(File(context.cacheDir, "speech"))
    private val loaded = arrayOfNulls<OfflineTts>(VoiceModel.entries.size)
    private val failed = BooleanArray(VoiceModel.entries.size)

    /** Kokoro's files are fetched separately (scripts/fetch-kokoro.sh), so a build can lack them. */
    private val hasKokoro: Boolean by lazy {
        val files = context.assets.list("$ASSET_ROOT/$KOKORO_DIR").orEmpty()
        // Both packs unpack to one folder. The other store's pack has different speakers behind the
        // same numbers, so it counts as missing rather than speaking in the wrong voice.
        files.contains(MODEL) && files.contains(CHINESE_LEXICON) != BuildConfig.WINDOWS_VOICES
    }

    /**
     * Kokoro needs about 700 MB while it speaks, enough to get the app killed on a small phone. Those
     * phones keep the light Piper voices in the picker; Chinese text still tries Kokoro, because it
     * is the only model that can read it at all.
     */
    private val kokoroFitsDevice: Boolean by lazy {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        !activityManager.isLowRamDevice && memory.totalMem >= MIN_KOKORO_RAM_BYTES
    }

    override suspend fun listVoices(): List<EngineVoice> = withContext(Dispatchers.IO) {
        if (BuildConfig.WINDOWS_VOICES && hasKokoro && kokoroFitsDevice) return@withContext WINDOWS_VOICES
        // The Piper model carries hundreds of speakers. Surfacing all of them would be a wall of
        // numbers with no way to tell them apart, so the picker offers a curated set of named presets
        // and the rest stay reachable only by an explicit speaker id.
        val available = ensureInitialized(VoiceModel.PIPER)?.numSpeakers() ?: return@withContext emptyList()
        val piper = NARRATOR_PRESETS.filter { it.speakerId < available }
            .map { preset ->
                EngineVoice(
                    id = voiceId(preset.speakerId),
                    displayName = preset.displayName,
                    locale = "en-US"
                )
            }
        // Kokoro is listed without loading it: its 160 MB model should load only when it speaks.
        val kokoro = if (!BuildConfig.WINDOWS_VOICES && hasKokoro && kokoroFitsDevice) {
            KOKORO_PRESETS.map { EngineVoice(id = kokoroVoiceId(it.speakerId), displayName = it.displayName, locale = it.locale) }
        } else {
            emptyList()
        }
        piper + kokoro
    }

    override suspend fun synthesize(text: String, voiceId: String, speed: Float): File? =
        withContext(Dispatchers.IO) {
            val route = route(text, voiceId)
            val key = "$MODEL_VERSION|$route|$speed|$text"
            turns.take(
                key = key,
                kept = {
                    val copy = File(liveOutputDir, "audio-${System.nanoTime()}.wav")
                    copy.takeIf { cache.copyTo(key, it) }
                },
                make = {
                    val file = generate(text, voiceId, speed, liveOutputDir)
                    if (file != null) cache.save(key, file)
                    if (isActive) file else null.also { file?.delete() }
                }
            )
        }

    override suspend fun prepare(voiceId: String, load: Boolean) = withContext(Dispatchers.IO) {
        if (load) {
            ensureInitialized(route(ENGLISH_SAMPLE, voiceId).model)
        } else {
            runCatching { unpack() }
        }
        Unit
    }

    override suspend fun forgetSpeech() = withContext(Dispatchers.IO) { cache.clear() }

    @Synchronized
    private fun unpack() {
        // Audio from a run that was killed is never played, only takes space.
        if (loaded.all { it == null }) liveOutputDir.deleteRecursively()
        extractBaseIfNeeded()
    }

    private fun generate(text: String, voiceId: String, speed: Float, outputDir: File): File? {
        if (text.isBlank()) return null
        val route = route(text, voiceId)
        val engine = ensureInitialized(route.model) ?: return null
        outputDir.mkdirs()
        val output = File(outputDir, "audio-${System.nanoTime()}.wav")
        val spoken = if (route.model == VoiceModel.KOKORO) kokoroText(text) else text
        return try {
            val audio = engine.generate(spoken, route.speakerId, speed.coerceIn(MIN_SPEED, MAX_SPEED))
            // save() writes a RIFF/WAV file, which is what MediaPlayer expects.
            if (audio.save(output.absolutePath) && output.length() > WAV_HEADER_BYTES) {
                output
            } else {
                Log.e(TAG, "Synthesis produced no audio: $route bytes=${output.length()}")
                output.delete()
                null
            }
        } catch (error: Exception) {
            Log.e(TAG, "Synthesis failed", error)
            output.delete()
            null
        }
    }

    @Synchronized
    private fun ensureInitialized(model: VoiceModel): OfflineTts? {
        loaded[model.ordinal]?.let { return it }
        if (failed[model.ordinal]) return null
        return runCatching {
            // espeak-ng reads its data directory off the real filesystem, so it cannot stay inside
            // the APK. Piper's small model is copied alongside it. Kokoro's ~170 MB is read straight
            // from the APK through the AssetManager instead, so it never takes disk space twice;
            // only its dataDir points at the extracted espeak copy.
            extractBaseIfNeeded()
            val modelConfig = when (model) {
                VoiceModel.PIPER -> OfflineTtsModelConfig(
                    vits = OfflineTtsVitsModelConfig(
                        model = File(runtimeDir, MODEL).absolutePath,
                        tokens = File(runtimeDir, TOKENS).absolutePath,
                        dataDir = File(runtimeDir, ESPEAK_DATA).absolutePath
                    ),
                    numThreads = threads,
                    provider = "cpu"
                )
                VoiceModel.KOKORO -> {
                    // Earlier versions unpacked Kokoro to disk; reclaim that space.
                    legacyKokoroDir.deleteRecursively()
                    OfflineTtsModelConfig(
                        kokoro = OfflineTtsKokoroModelConfig(
                            model = "$KOKORO_ASSETS/$MODEL",
                            voices = "$KOKORO_ASSETS/voices.bin",
                            tokens = "$KOKORO_ASSETS/$TOKENS",
                            dataDir = File(runtimeDir, ESPEAK_DATA).absolutePath,
                            lexicon = if (BuildConfig.WINDOWS_VOICES) {
                                ""
                            } else {
                                listOf("lexicon-us-en.txt", CHINESE_LEXICON)
                                    .joinToString(",") { "$KOKORO_ASSETS/$it" }
                            }
                        ),
                        numThreads = threads,
                        provider = "cpu"
                    )
                }
            }
            OfflineTts(
                // With an AssetManager, sherpa-onnx opens every model path in the APK.
                assetManager = if (model == VoiceModel.KOKORO) context.assets else null,
                config = OfflineTtsConfig(
                    model = modelConfig,
                    // Reads Chinese numbers, dates and phone numbers the way a person would.
                    ruleFsts = if (model == VoiceModel.KOKORO && !BuildConfig.WINDOWS_VOICES) {
                        listOf("phone-zh.fst", "date-zh.fst", "number-zh.fst")
                            .joinToString(",") { "$KOKORO_ASSETS/$it" }
                    } else {
                        ""
                    }
                )
            )
        }.onFailure { error ->
            failed[model.ordinal] = true
            Log.e(TAG, "Unable to initialize sherpa-onnx TTS ($model)", error)
        }.getOrNull()?.also { loaded[model.ordinal] = it }
    }

    private val threads: Int by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        val speeds = (0 until cores).mapNotNull { core ->
            runCatching { File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrNull()
        }
        voiceThreads(cores, speeds).also { Log.i(TAG, "The voice uses $it of $cores cores, $speeds") }
    }

    /**
     * Copies the Piper model and the shared espeak data out of assets on first run. Guarded by a
     * marker file holding the asset version rather than by mere existence: an upgrade that ships a
     * different model must overwrite the old one, and a copy interrupted halfway must not be
     * mistaken for a finished one. Kokoro is skipped: it is read straight from the APK.
     */
    private fun extractBaseIfNeeded() {
        val marker = File(runtimeDir, MARKER)
        if (marker.isFile && marker.readText() == MODEL_VERSION) return
        runtimeDir.deleteRecursively()
        runtimeDir.mkdirs()
        context.assets.list(ASSET_ROOT).orEmpty()
            .filter { it != KOKORO_DIR }
            .forEach { child -> copyAssetTree("$ASSET_ROOT/$child", File(runtimeDir, child)) }
        marker.writeText(MODEL_VERSION)
    }

    private fun copyAssetTree(assetPath: String, target: File) {
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                target.outputStream().use(input::copyTo)
            }
            return
        }
        target.mkdirs()
        children.forEach { child -> copyAssetTree("$assetPath/$child", File(target, child)) }
    }

    internal enum class VoiceModel { PIPER, KOKORO }

    internal data class Route(val model: VoiceModel, val speakerId: Int)

    companion object {
        // Bumped when the extracted files change: -3 replaces copies whose tokens.txt had CRLF endings.
        const val MODEL_VERSION = "piper-libritts-r-medium-int8-3"
        private const val ASSET_ROOT = "sherpa"
        private const val KOKORO_DIR = "kokoro"
        private const val KOKORO_ASSETS = "$ASSET_ROOT/$KOKORO_DIR"
        private const val MODEL = "model.onnx"
        private const val CHINESE_LEXICON = "lexicon-zh.txt"
        private const val TOKENS = "tokens.txt"
        private const val ESPEAK_DATA = "espeak-ng-data"
        private const val MARKER = ".model-version"
        private const val TAG = "SherpaTtsEngine"
        private const val ENGLISH_SAMPLE = "Hello"
        private const val WAV_HEADER_BYTES = 44L
        private const val MIN_SPEED = 0.5f
        private const val MAX_SPEED = 2f
        private const val DEFAULT_SPEAKER_ID = 79
        private const val MIN_KOKORO_RAM_BYTES = 3L * 1024 * 1024 * 1024

        /** Kokoro v1.1 speaker ids: 0–2 English female, 3–57 Chinese female, 58–102 Chinese male. */
        private const val FIRST_CHINESE_SPEAKER = 3
        private const val DEFAULT_KOKORO_ENGLISH_SPEAKER = 0
        private const val DEFAULT_CHINESE_SPEAKER = 3

        const val VOICE_ID_PREFIX = "sherpa:"
        private const val KOKORO_PREFIX = "${VOICE_ID_PREFIX}kokoro:"

        /** A prefix of its own: speaker 1 here is Bella, and in the other pack it is Sol. */
        private const val WINDOWS_PREFIX = "${VOICE_ID_PREFIX}kokoro-en:"

        /**
         * Voice ids carry the speaker id so a selection survives a model upgrade that renames presets.
         * The prefix is also what retires a voice id persisted by the previous engine: an id that
         * doesn't match is treated as unset and falls back to [DEFAULT_VOICE], so no migration step
         * is needed for the settings store.
         */
        fun voiceId(speakerId: Int): String = "${VOICE_ID_PREFIX}libritts:$speakerId"

        fun kokoroVoiceId(speakerId: Int): String = "$KOKORO_PREFIX$speakerId"

        fun windowsVoiceId(speakerId: Int): String = "$WINDOWS_PREFIX$speakerId"

        val DEFAULT_VOICE: String =
            if (BuildConfig.WINDOWS_VOICES) windowsVoiceId(0) else voiceId(DEFAULT_SPEAKER_ID)

        /**
         * Picks the model and speaker for one sentence. The text's language decides first, because
         * Piper cannot read Chinese at all and an English narrator reading Chinese sounds wrong; the
         * chosen voice is honoured whenever it fits that language. Choosing any Kokoro voice keeps
         * English on Kokoro too, so the higher-quality choice carries across a mixed book.
         */
        internal fun route(
            text: String,
            voiceId: String,
            englishOnly: Boolean = BuildConfig.WINDOWS_VOICES
        ): Route {
            val kokoroSpeaker = voiceId.takeIf { it.startsWith(KOKORO_PREFIX) }
                ?.substringAfterLast(':')?.toIntOrNull()
            return when {
                voiceId.startsWith(WINDOWS_PREFIX) ->
                    Route(VoiceModel.KOKORO, voiceId.substringAfterLast(':').toIntOrNull() ?: 0)
                text.any(::isHan) && !englishOnly -> Route(
                    VoiceModel.KOKORO,
                    kokoroSpeaker?.takeIf { it >= FIRST_CHINESE_SPEAKER } ?: DEFAULT_CHINESE_SPEAKER
                )
                kokoroSpeaker != null -> Route(
                    VoiceModel.KOKORO,
                    kokoroSpeaker.takeIf { it < FIRST_CHINESE_SPEAKER } ?: DEFAULT_KOKORO_ENGLISH_SPEAKER
                )
                else -> Route(VoiceModel.PIPER, voiceId.substringAfterLast(':', "").toIntOrNull() ?: DEFAULT_SPEAKER_ID)
            }
        }

        /** The voice that actually speaks [text], which differs from the chosen one for Chinese text. */
        fun spokenVoiceId(
            text: String,
            voiceId: String,
            englishOnly: Boolean = BuildConfig.WINDOWS_VOICES
        ): String = when {
            voiceId.startsWith(WINDOWS_PREFIX) -> voiceId
            else -> route(text, voiceId, englishOnly).let {
                if (it.model == VoiceModel.KOKORO) kokoroVoiceId(it.speakerId) else voiceId(it.speakerId)
            }
        }

        /**
         * One thread for each of the phone's quick cores, up to four. Work is shared out evenly, so a single thread
         * that lands on a slow core keeps all the others waiting. [speeds] is empty where the phone doesn't say.
         */
        internal fun voiceThreads(cores: Int, speeds: List<Int>): Int {
            val slowest = speeds.minOrNull()
            val quick = if (speeds.size == cores && slowest != null) speeds.count { it > slowest * 1.1 } else 0
            return (if (quick >= 2) quick else cores).coerceIn(1, 4)
        }

        /**
         * Kokoro's token table holds only ASCII punctuation, so full-width Chinese marks reach it as
         * unknown tokens and lose their pause. They are swapped for the ASCII mark with the same pause.
         */
        internal fun kokoroText(text: String): String = buildString(text.length) {
            text.forEach { char -> append(KOKORO_PUNCTUATION[char] ?: char) }
        }

        private val KOKORO_PUNCTUATION = mapOf(
            '，' to ',', '、' to ',', '。' to '.', '！' to '!', '？' to '?', '：' to ':', '；' to ';',
            '（' to '(', '）' to ')', '「' to '“', '」' to '”', '『' to '“', '』' to '”',
            '《' to '“', '》' to '”', '【' to '(', '】' to ')', '～' to '—'
        )

        private fun isHan(char: Char): Boolean =
            Character.UnicodeScript.of(char.code) == Character.UnicodeScript.HAN

        data class NarratorPreset(val speakerId: Int, val displayName: String)

        /**
         * Hand-picked speakers from the bundled multi-speaker model. Chosen for narration: even pace,
         * clear diction, no strong accent colouring. Ids are stable properties of the model file.
         */
        val NARRATOR_PRESETS = listOf(
            NarratorPreset(79, "Ada"),
            NarratorPreset(109, "Bennett"),
            NarratorPreset(1263, "Clara"),
            NarratorPreset(92, "Dorian"),
            NarratorPreset(233, "Elise"),
            NarratorPreset(500, "Felix"),
            NarratorPreset(696, "Greta"),
            NarratorPreset(830, "Hugo")
        )

        private fun windowsVoice(speakerId: Int, name: String, locale: String, gender: String, pro: Boolean = true) =
            EngineVoice(windowsVoiceId(speakerId), name, locale, gender, requiresPro = pro)

        /** Names, order and free set as in the Windows app's VoiceCatalog; ids are Kokoro v0.19 speakers. */
        internal val WINDOWS_VOICES = listOf(
            windowsVoice(0, "Classic", "en-US", "Female", pro = false),
            windowsVoice(1, "Bella", "en-US", "Female"),
            windowsVoice(2, "Nicole", "en-US", "Female"),
            windowsVoice(3, "Sarah", "en-US", "Female"),
            windowsVoice(4, "Sky", "en-US", "Female"),
            windowsVoice(5, "Adam", "en-US", "Male", pro = false),
            windowsVoice(6, "Michael", "en-US", "Male"),
            windowsVoice(7, "Emma", "en-GB", "Female", pro = false),
            windowsVoice(8, "Isabella", "en-GB", "Female"),
            windowsVoice(9, "George", "en-GB", "Male"),
            windowsVoice(10, "Lewis", "en-GB", "Male")
        )

        /** What to show before [listVoices] has looked at the phone. */
        internal val STARTING_VOICES: List<EngineVoice> =
            if (BuildConfig.WINDOWS_VOICES) {
                WINDOWS_VOICES
            } else {
                NARRATOR_PRESETS.map { EngineVoice(voiceId(it.speakerId), it.displayName, "en-US") }
            }

        internal data class KokoroPreset(val speakerId: Int, val displayName: String, val locale: String)

        // ponytail: the Chinese picks are the first speakers of each range, not yet chosen by ear;
        // listen on a device and swap in the clearest narrators.
        internal val KOKORO_PRESETS = listOf(
            KokoroPreset(0, "Maple (HD)", "en-US"),
            KokoroPreset(1, "Sol (HD)", "en-US"),
            KokoroPreset(2, "Vale (HD)", "en-GB"),
            KokoroPreset(3, "女声 1 (HD)", "zh-CN"),
            KokoroPreset(4, "女声 2 (HD)", "zh-CN"),
            KokoroPreset(58, "男声 1 (HD)", "zh-CN"),
            KokoroPreset(59, "男声 2 (HD)", "zh-CN")
        )
    }
}
