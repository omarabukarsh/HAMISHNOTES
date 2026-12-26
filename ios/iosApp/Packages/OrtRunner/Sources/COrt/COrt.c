#include "COrt.h"
#include "onnxruntime_c_api.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define MAX_IO 8
typedef struct { OrtSession *s; char *names[MAX_IO]; size_t n; } Net;

static const OrtApi *api(void) {
  return OrtGetApiBase()->GetApi(ORT_API_VERSION);
}

/// true = فشل.
static int bad(const OrtApi *g, OrtStatus *e, char *err, size_t len) {
  if (!e) return 0;
  if (err && len) snprintf(err, len, "%s", g->GetErrorMessage(e));
  g->ReleaseStatus(e);
  return 1;
}

void ort_close(void *v) {
  Net *s = v;
  const OrtApi *g = api();
  if (!s || !g) return;
  OrtAllocator *a = NULL;
  if (!bad(g, g->GetAllocatorWithDefaultOptions(&a), NULL, 0))
    for (size_t i = 0; i < s->n; i++) if (s->names[i]) bad(g, g->AllocatorFree(a, s->names[i]), NULL, 0);
  if (s->s) g->ReleaseSession(s->s);
  free(s);
}

void *ort_open(const char *path, int threads, char *err, size_t len) {
  // بيئة واحدة طوال عمر التطبيق. الاستدعاء من مكان واحد في كل مرة (RichReader).
  static OrtEnv *env = NULL;
  const OrtApi *g = api();
  if (!g) { if (err && len) snprintf(err, len, "ONNX Runtime API %d is missing", ORT_API_VERSION); return NULL; }
  if (!env && bad(g, g->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "hamish", &env), err, len)) return NULL;
  OrtSessionOptions *o = NULL;
  if (bad(g, g->CreateSessionOptions(&o), err, len)) return NULL;
  Net *s = calloc(1, sizeof(Net));
  OrtAllocator *a = NULL;
  int fail = !s
    || bad(g, g->SetIntraOpNumThreads(o, threads), err, len)
    || bad(g, g->SetInterOpNumThreads(o, 1), err, len)
    || bad(g, g->DisableMemPattern(o), err, len)
    // دون هذا تبقى الخيوط تدور في الانتظار وتستهلك البطارية
    || bad(g, g->AddSessionConfigEntry(o, "session.intra_op.allow_spinning", "0"), err, len)
    || bad(g, g->CreateSession(env, path, o, &s->s), err, len)
    || bad(g, g->GetAllocatorWithDefaultOptions(&a), err, len)
    || bad(g, g->SessionGetOutputCount(s->s, &s->n), err, len);
  g->ReleaseSessionOptions(o);
  if (!fail) {
    if (s->n > MAX_IO) s->n = MAX_IO;
    for (size_t i = 0; i < s->n && !fail; i++) fail = bad(g, g->SessionGetOutputName(s->s, i, a, &s->names[i]), err, len);
  }
  if (fail) { ort_close(s); return NULL; }
  return s;
}

int ort_run(void *v, const OrtIn *in, int count, OrtOut *out, int maxOut, char *err, size_t len) {
  Net *s = v;
  const OrtApi *g = api();
  if (!s || !g || count > MAX_IO) return -1;
  int no = (int)s->n < maxOut ? (int)s->n : maxOut, fail = 0;
  OrtMemoryInfo *m = NULL;
  OrtValue *iv[MAX_IO] = {0}, *ov[MAX_IO] = {0};
  const char *names[MAX_IO];
  for (int k = 0; k < no; k++) { out[k].f = NULL; out[k].n = 0; out[k].rank = 0; }
  fail = bad(g, g->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &m), err, len);
  for (int k = 0; k < count && !fail; k++) {
    size_t c = 1;
    for (int r = 0; r < in[k].rank; r++) c *= (size_t)in[k].shape[r];
    names[k] = in[k].name;
    fail = in[k].i
      ? bad(g, g->CreateTensorWithDataAsOrtValue(m, (void *)in[k].i, c * 8, in[k].shape, (size_t)in[k].rank, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &iv[k]), err, len)
      : bad(g, g->CreateTensorWithDataAsOrtValue(m, (void *)in[k].f, c * 4, in[k].shape, (size_t)in[k].rank, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &iv[k]), err, len);
  }
  if (!fail) fail = bad(g, g->Run(s->s, NULL, names, (const OrtValue *const *)iv, (size_t)count, (const char *const *)s->names, (size_t)no, ov), err, len);
  for (int k = 0; k < no && !fail; k++) {
    OrtTensorTypeAndShapeInfo *t = NULL;
    size_t rank = 0, c = 0;
    ONNXTensorElementDataType ty;
    void *p = NULL;
    fail = bad(g, g->GetTensorTypeAndShape(ov[k], &t), err, len);
    if (fail) break;
    fail = bad(g, g->GetDimensionsCount(t, &rank), err, len) || rank > 8
      || bad(g, g->GetDimensions(t, out[k].shape, rank), err, len)
      || bad(g, g->GetTensorShapeElementCount(t, &c), err, len)
      || bad(g, g->GetTensorElementType(t, &ty), err, len)
      || bad(g, g->GetTensorMutableData(ov[k], &p), err, len);
    g->ReleaseTensorTypeAndShapeInfo(t);
    if (fail) break;
    out[k].rank = (int)rank;
    out[k].n = c;
    out[k].f = malloc(c * 4 + 4);
    if (!out[k].f) { fail = 1; break; }
    if (ty == ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT) memcpy(out[k].f, p, c * 4);
    else if (ty == ONNX_TENSOR_ELEMENT_DATA_TYPE_INT32) for (size_t q = 0; q < c; q++) out[k].f[q] = (float)((int32_t *)p)[q];
    else if (ty == ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64) for (size_t q = 0; q < c; q++) out[k].f[q] = (float)((int64_t *)p)[q];
    else fail = 1;
  }
  for (int k = 0; k < no; k++) if (ov[k]) g->ReleaseValue(ov[k]);
  for (int k = 0; k < count; k++) if (iv[k]) g->ReleaseValue(iv[k]);
  if (m) g->ReleaseMemoryInfo(m);
  if (fail) { for (int k = 0; k < no; k++) { free(out[k].f); out[k].f = NULL; } return -1; }
  return no;
}

void ort_free(float *p) { free(p); }
