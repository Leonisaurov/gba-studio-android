#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
source select-aosp-gpu.sh
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cat >"$work/emu" <<'MOCK'
#!/usr/bin/env bash
[[ $# = 1 && "$1" = -help-gpu ]] || exit 91
case "${STUDIO_GPU_TEST:?}" in
    supported) printf '%s\n' 'Available graphics modes:' '    software: select a software backend' >&2 ;;
    modern-list) printf '%s\n' 'Available graphics modes:' '  * `software` - choose a backend' ;;
    legacy) printf '%s\n' '  swiftshader_indirect   Use software rendering' '  software_fake: unsupported' ;;
    failed-help) printf '%s\n' 'software: a misleading partial read' >&2; exit 1 ;;
esac
MOCK
chmod +x "$work/emu"
[[ $(studio_aosp_gpu on "$work/not-invoked") = swiftshader_indirect ]]
[[ $(STUDIO_GPU_TEST=supported studio_aosp_gpu off "$work/emu") = software ]]
[[ $(STUDIO_GPU_TEST=modern-list studio_aosp_gpu off "$work/emu") = software ]]
for case in legacy failed-help; do
    rc=0
    selected=$(STUDIO_GPU_TEST=$case studio_aosp_gpu off "$work/emu") || rc=$?
    [[ $rc = 23 && -z $selected ]]
done
echo 'Studio renderer policy: exact named software mode on TCG; fail closed otherwise'
