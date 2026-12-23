#ifndef HAMISH_ORT_H
#define HAMISH_ORT_H
#include <stddef.h>
#include <stdint.h>

/// مدخل واحد: f لأعداد عشرية أو i لأعداد صحيحة (64 بت).
typedef struct { const char *name; const float *f; const int64_t *i; int64_t shape[8]; int rank; } OrtIn;
/// ناتج واحد (يُحرَّر بـ ort_free).
typedef struct { float *f; size_t n; int64_t shape[8]; int rank; } OrtOut;

/// يفتح نموذجًا. NULL عند الفشل، والسبب في err.
void *ort_open(const char *path, int threads, char *err, size_t errLen);
/// يعيد عدد النواتج، أو -1 عند الفشل والسبب في err.
int ort_run(void *session, const OrtIn *in, int count, OrtOut *out, int maxOut, char *err, size_t errLen);
void ort_free(float *p);
void ort_close(void *session);
#endif
