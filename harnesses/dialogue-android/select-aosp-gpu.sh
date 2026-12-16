#!/usr/bin/env bash
# Source-only selector. No emulator boot or device permission changes.
studio_aosp_gpu(){
    local accel=$1 emulator=$2 help
    case "$accel" in
        on) printf '%s\n' swiftshader_indirect ;;
        off)
            help=$(timeout 8 "$emulator" -help-gpu 2>&1) || return 23
            # Accept a named mode, not prose such as "using software rendering."
            if grep -Eiq "^[[:space:]]*([-*][[:space:]]+)?['\`\"]?software['\`\"]?([[:space:]]*[:=-]|[[:space:]]{2,}|[[:space:]]*$)" <<<"$help"; then
                printf '%s\n' software
            else
                return 23
            fi ;;
        *) return 2 ;;
    esac
}
