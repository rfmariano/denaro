#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEVICE="${ANDROID_SERIAL:-}"
REFERENCE_DATE="$(date +%F)"
COMPOSE_ONLY=false
LOCALES="en it es"

while (($#)); do
    case "$1" in
        --device)
            DEVICE="${2:?Missing serial after --device}"
            shift 2
            ;;
        --date)
            REFERENCE_DATE="${2:?Missing YYYY-MM-DD after --date}"
            shift 2
            ;;
        --locales)
            LOCALES="${2:?Missing space-separated locales after --locales}"
            shift 2
            ;;
        --compose-only)
            COMPOSE_ONLY=true
            shift
            ;;
        *)
            echo "Unknown argument: $1" >&2
            exit 2
            ;;
    esac
done

for command in python3 rsvg-convert magick; do
    command -v "$command" >/dev/null || {
        echo "Missing required command: $command" >&2
        exit 1
    }
done

if [[ "$COMPOSE_ONLY" != true ]]; then
    for command in adb android; do
        command -v "$command" >/dev/null || {
            echo "Missing required command: $command" >&2
            exit 1
        }
    done
fi

if [[ "$COMPOSE_ONLY" != true && -z "$DEVICE" ]]; then
    mapfile -t DEVICES < <(adb devices -l | awk '$2 == "device" && $1 !~ /^emulator-/ { print $1 }')
    if ((${#DEVICES[@]} != 1)); then
        echo "Connect exactly one physical Android device or pass --device SERIAL." >&2
        exit 1
    fi
    DEVICE="${DEVICES[0]}"
fi

if [[ "$COMPOSE_ONLY" != true ]] && adb -s "$DEVICE" shell getprop ro.kernel.qemu | tr -d '\r' | grep -q '^1$'; then
    echo "Refusing to capture marketing assets from an emulator." >&2
    exit 1
fi

RAW_DIR="$PROJECT_DIR/build/marketing-assets/raw"
README_DIR="$PROJECT_DIR/docs/assets/readme"
PLAY_DIR="$PROJECT_DIR/app/src/main/play/listings"
APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
COMPONENT="it.rfmariano.denaro/.debug.MarketingCaptureActivity"
mkdir -p \
    "$RAW_DIR" \
    "$README_DIR" \
    "$PLAY_DIR/en-US/graphics/icon" \
    "$PLAY_DIR/en-US/graphics/phone-screenshots" \
    "$PLAY_DIR/it-IT/graphics/icon" \
    "$PLAY_DIR/it-IT/graphics/phone-screenshots" \
    "$PLAY_DIR/es-ES/graphics/icon" \
    "$PLAY_DIR/es-ES/graphics/phone-screenshots"

if [[ "$COMPOSE_ONLY" != true ]]; then
    "$PROJECT_DIR/gradlew" :app:assembleDebug
    android run --debug --device="$DEVICE" --apks="$APK"
    adb -s "$DEVICE" shell am clear-debug-app
fi

expected_text() {
    local locale="$1"
    local scenario="$2"
    case "$locale:$scenario" in
        en:home) echo "Balances" ;;
        it:home) echo "Saldi" ;;
        es:home) echo "Saldos" ;;
        en:insights) echo "By category" ;;
        it:insights) echo "Per categoria" ;;
        es:insights) echo "Por categoría" ;;
        en:accounts) echo "Everyday" ;;
        it:accounts) echo "Conto quotidiano" ;;
        es:accounts) echo "Cuenta diaria" ;;
        en:account_detail) echo "Current balance" ;;
        it:account_detail) echo "Saldo attuale" ;;
        es:account_detail) echo "Saldo actual" ;;
        # Every movement row is prefixed with its account name, so this stays on the first screen
        # no matter which reference date the run uses. A specific transaction does not: the list is
        # newest-first, so day-gated entries near the start of the month fall below the fold.
        en:activity) echo "Everyday" ;;
        it:activity) echo "Conto quotidiano" ;;
        es:activity) echo "Cuenta diaria" ;;
        en:search) echo "Dinner with friends" ;;
        it:search) echo "Cena con amici" ;;
        es:search) echo "Cena con amigos" ;;
        en:debts|it:debts|es:debts) echo "Alex" ;;
        en:categories) echo "Home" ;;
        it:categories) echo "Casa" ;;
        es:categories) echo "Hogar" ;;
    esac
}

capture() {
    local locale="$1"
    local theme="$2"
    local scenario="$3"
    local output="$RAW_DIR/${locale}-${scenario}-${theme}.png"
    local expected
    expected="$(expected_text "$locale" "$scenario")"

    adb -s "$DEVICE" shell am force-stop it.rfmariano.denaro
    adb -s "$DEVICE" shell am start -W -n "$COMPONENT" \
        --es locale "$locale" \
        --es theme "$theme" \
        --es scenario "$scenario" \
        --es reference_date "$REFERENCE_DATE" >/dev/null

    local ready=false
    for _ in {1..30}; do
        if android layout --device="$DEVICE" | grep -Fq "$expected"; then
            ready=true
            break
        fi
        sleep 0.5
    done
    if [[ "$ready" != true ]]; then
        echo "Timed out waiting for $locale/$theme/$scenario ($expected)." >&2
        exit 1
    fi
    # Allow brief layout/scroll settling after target text enters the hierarchy.
    sleep 0.3
    android screen capture --device="$DEVICE" -o "$output"
}

if [[ "$COMPOSE_ONLY" != true ]]; then
    mapfile -t CAPTURES < <(python3 "$PROJECT_DIR/tools/render-marketing-assets.py" --list-captures $LOCALES)
    for entry in "${CAPTURES[@]}"; do
        read -r locale theme scenario <<< "$entry"
        capture "$locale" "$theme" "$scenario"
    done
fi

python3 "$PROJECT_DIR/tools/render-marketing-assets.py" \
    --raw-dir "$RAW_DIR" \
    --readme-dir "$README_DIR" \
    --play-dir "$PLAY_DIR"

for locale in en-US it-IT es-ES; do
    cp "$PROJECT_DIR/app/src/main/ic_launcher-playstore.png" \
        "$PLAY_DIR/$locale/graphics/icon/icon.png"
done

magick identify \
    "$README_DIR"/*.png \
    "$PLAY_DIR"/*/graphics/icon/*.png \
    "$PLAY_DIR"/*/graphics/phone-screenshots/*.png
echo "Marketing assets updated in docs/assets/readme and app/src/main/play."
