// Speaks lines with the phone build of the voice engine: how fast, and whether any comes out as noise or cut short.
// Usage: speak <voice folder> <model> <threads> <lines>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "sherpa-onnx/c-api/c-api.h"
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
int main(int n, char **a) {
  const char *who[] = {"The ferryman", "Nobody in the village", "An old friend of my mother's", "She", "The captain, who had not slept,"};
  const char *did[] = {"walked across the ice with a lantern", "asked what the noise had been", "said nothing", "counted the money twice and put it back in the drawer", "waited"};
  const char *when[] = {"before the sun was up.", "in 1947!", "for a long time after that, though it was late and the others had gone home.", "again?", "until three."};
  char voices[512], tokens[512], data[512];
  snprintf(voices, 512, "%s/voices.bin", a[1]); snprintf(tokens, 512, "%s/tokens.txt", a[1]); snprintf(data, 512, "%s/espeak-ng-data", a[1]);
  SherpaOnnxOfflineTtsConfig c; memset(&c, 0, sizeof c);
  c.model.kokoro.model = a[2]; c.model.kokoro.voices = voices; c.model.kokoro.tokens = tokens; c.model.kokoro.data_dir = data;
  c.model.kokoro.length_scale = 1; c.model.num_threads = atoi(a[3]); c.model.provider = "cpu"; c.max_num_sentences = 1;
  double t = now();
  const SherpaOnnxOfflineTts *tts = SherpaOnnxCreateOfflineTts(&c);
  if (!tts) { puts("could not load the voice"); return 1; }
  double loaded = now() - t, spoke = 0, heard = 0; int bad = 0, lines = atoi(a[4]);
  for (int i = 0; i < lines; i++) {
    int k = (i * 7) % 125; char text[300];
    snprintf(text, 300, "%s %s %s", who[k / 25], did[k / 5 % 5], when[k % 5]);
    t = now();
    const SherpaOnnxGeneratedAudio *g = SherpaOnnxOfflineTtsGenerate(tts, text, i % 11, 1.0f);
    spoke += now() - t; heard += (double)g->n / g->sample_rate;
    double sum = 0; int pinned = 0, odd = 0;
    for (int j = 0; j < g->n; j++) { float s = g->samples[j]; if (!isfinite(s)) odd++; else sum += s * s; if (fabsf(s) > .985f) pinned++; }
    double level = sqrt(sum / (g->n ? g->n : 1));
    if (odd || pinned > .002 * g->n || level < .01 || level > .3 || g->n < 12000) { bad++; printf("BAD: %s (%d) %.3f %d\n", text, i % 11, level, g->n); }
    SherpaOnnxDestroyOfflineTtsGeneratedAudio(g);
  }
  printf("%s threads: loaded in %.1f s; %.2f s of work for a second of speech; %d lines, %d bad\n", a[3], loaded, spoke / heard, lines, bad);
  return bad > 0;
}
