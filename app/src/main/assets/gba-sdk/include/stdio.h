#ifndef GBA_STUDIO_STDIO_H
#define GBA_STUDIO_STDIO_H

#include <stddef.h>
#include <stdarg.h>

/* Debug-only stdout for mGBA's in-app console. There is no FILE or filesystem. */
int printf(const char* format, ...);
int vprintf(const char* format, va_list arguments);
int snprintf(char* destination, size_t capacity, const char* format, ...);
int vsnprintf(char* destination, size_t capacity, const char* format, va_list arguments);
int puts(const char* text);
int putchar(int character);

#endif
