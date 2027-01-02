// Speaks lines with the phone build of the voice engine: how fast, and whether any comes out as noise or cut short.
// Usage: speak <voice folder> <model> <threads> <lines>
#define _GNU_SOURCE
#include <dlfcn.h>
#include <math.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <ucontext.h>
#include <unistd.h>
#include <unwind.h>
#include "sherpa-onnx/c-api/c-api.h"
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec + t.tv_nsec / 1e9; }
// Says where the engine stopped, if it does.
static void where(uintptr_t at) { Dl_info d; if (dladdr((void *)at, &d)) printf("  at %s+0x%lx %s\n", d.dli_fname, (long)(at - (uintptr_t)d.dli_fbase), d.dli_sname ? d.dli_sname : ""); }
static _Unwind_Reason_Code step(struct _Unwind_Context *c, void *left) { where(_Unwind_GetIP(c)); return --*(int *)left ? _URC_NO_REASON : _URC_END_OF_STACK; }
static void stopped(int sig, siginfo_t *i, void *u) {
  ucontext_t *c = u; unsigned code = 0; if (sig == SIGILL) code = *(unsigned *)c->uc_mcontext.pc;
  printf("STOPPED by signal %d at address %p, instruction %08x\n", sig, i->si_addr, code);
  where(c->uc_mcontext.pc); where(c->uc_mcontext.regs[30]); int left = 24; _Unwind_Backtrace(step, &left); fflush(stdout); _exit(3);
}
int main(int n, char **a) {
  setvbuf(stdout, 0, _IOLBF, 0);
  struct sigaction act = {.sa_sigaction = stopped, .sa_flags = SA_SIGINFO}; sigaction(SIGSEGV, &act, 0); sigaction(SIGILL, &act, 0); sigaction(SIGBUS, &act, 0);
  if (n == 2) { // only whether the library the app itself loads finds everything it needs
    void *lib = dlopen(a[1], RTLD_NOW); printf("%s: %s\n", a[1], lib ? "loads, and finds all it needs" : dlerror());
    return !lib || !dlsym(lib, "Java_com_k2fsa_sherpa_onnx_OfflineTts_newFromFile");
  }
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
