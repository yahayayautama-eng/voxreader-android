import com.k2fsa.sherpa.onnx.*;

/** The same calls the app makes, through the same Java and native library, on Android's own runtime. */
public class Speak {
    public static void main(String[] a) {
        OfflineTtsConfig c = new OfflineTtsConfig();
        OfflineTtsKokoroModelConfig k = c.getModel().getKokoro();
        k.setModel(a[0] + "/model.int8.onnx"); k.setVoices(a[0] + "/voices.bin"); k.setTokens(a[0] + "/tokens.txt"); k.setDataDir(a[0] + "/espeak-ng-data");
        c.getModel().setNumThreads(4);
        long t = System.nanoTime();
        OfflineTts tts = new OfflineTts(null, c);
        System.out.println("as the app calls it: loaded in " + (System.nanoTime() - t) / 1000000 + " ms, " + tts.numSpeakers() + " voices");
        String[] lines = {"The river had frozen in a single night.", "He did not look back, and nobody in the village spoke for a long time after that.", "Then the wind turned."};
        double heard = 0; t = System.nanoTime();
        for (int i = 0; i < 12; i++) {
            GeneratedAudio g = tts.generate(lines[i % 3], i % 11, 1f);
            heard += (double) g.getSamples().length / g.getSampleRate();
        }
        System.out.printf("as the app calls it: %.2f s of work for a second of speech, %.0f s spoken%n", (System.nanoTime() - t) / 1e9 / heard, heard);
        tts.release();
        System.exit(0);
    }
}
