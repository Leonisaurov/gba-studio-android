#ifndef GBA_STUDIO_STDLIB_H
#define GBA_STUDIO_STDLIB_H
#include <stddef.h>
void* malloc(size_t size);
void free(void* pointer);
void* calloc(size_t count, size_t size);
void* realloc(void* pointer, size_t size);
void srand(unsigned int seed);
int rand(void);
int abs(int value);
long labs(long value);
#define RAND_MAX 32767
#endif
