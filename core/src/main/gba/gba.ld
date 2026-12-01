OUTPUT_FORMAT("elf32-littlearm")
ENTRY(_start)
SECTIONS
{
    . = 0x080000C0;
    .text : { KEEP(*(.text.start)) *(.text*) *(.rodata*) }
    /DISCARD/ : { *(.comment*) *(.ARM.exidx*) *(.ARM.extab*) *(.data*) *(.bss*) *(.eh_frame*) }
}
