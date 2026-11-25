#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")/.."

mode="${1:---demo}"
naver="${2:-}"
keys_file=secrets/directions.env
if [[ "$mode" == --save-keys && $# -eq 1 ]]; then
    if [[ -e "$keys_file" || -L "$keys_file" ]]; then
        printf '이미 %s 파일이 있습니다. 키를 바꾸려면 이 파일을 편집하세요.\n' "$keys_file" >&2
        exit 1
    fi
    naver=--naver
elif [[ $# -gt 2 || ( "$mode" != --demo && "$mode" != --firebase ) || ( -n "$naver" && "$naver" != --naver ) ]]; then
    printf '사용법: %s [--demo|--firebase] [--naver] 또는 %s --save-keys\n' "$0" "$0" >&2
    exit 2
elif [[ -f "$keys_file" ]]; then
    while IFS='=' read -r name value || [[ -n "$name" ]]; do
        case "$name" in
            KAKAO_MAP_REST_API_KEY)
                KAKAO_MAP_REST_API_KEY="${KAKAO_MAP_REST_API_KEY:-$value}" ;;
            NAVER_DIRECTIONS_CLIENT_ID)
                NAVER_DIRECTIONS_CLIENT_ID="${NAVER_DIRECTIONS_CLIENT_ID:-$value}" ;;
            NAVER_DIRECTIONS_CLIENT_SECRET)
                NAVER_DIRECTIONS_CLIENT_SECRET="${NAVER_DIRECTIONS_CLIENT_SECRET:-$value}" ;;
        esac
    done < "$keys_file"
fi

if [[ -z "${KAKAO_MAP_REST_API_KEY:-}" ]]; then
    read -rsp '카카오 REST API 키 (입력은 화면에 표시되지 않음): ' KAKAO_MAP_REST_API_KEY
    printf '\n'
fi
if [[ -z "$KAKAO_MAP_REST_API_KEY" ]]; then
    printf '카카오 REST API 키가 필요합니다.\n' >&2
    exit 1
fi

if [[ "$naver" == --naver ]]; then
    if [[ -z "${NAVER_DIRECTIONS_CLIENT_ID:-}" ]]; then
        read -rsp '네이버 Directions 5 Client ID (숨김 입력): ' NAVER_DIRECTIONS_CLIENT_ID
        printf '\n'
    fi
    if [[ -z "${NAVER_DIRECTIONS_CLIENT_SECRET:-}" ]]; then
        read -rsp '네이버 Directions 5 Client Secret (숨김 입력): ' NAVER_DIRECTIONS_CLIENT_SECRET
        printf '\n'
    fi
    if [[ -z "$NAVER_DIRECTIONS_CLIENT_ID" || -z "$NAVER_DIRECTIONS_CLIENT_SECRET" ]]; then
        printf '네이버 Directions 5 인증 정보 두 값이 필요합니다.\n' >&2
        exit 2
    fi
fi
if [[ -n "${NAVER_DIRECTIONS_CLIENT_ID:-}" && -n "${NAVER_DIRECTIONS_CLIENT_SECRET:-}" ]]; then
    export NAVER_DIRECTIONS_CLIENT_ID NAVER_DIRECTIONS_CLIENT_SECRET
fi

if [[ "$mode" == --save-keys ]]; then
    (
        umask 077
        mkdir -p secrets
        set -o noclobber
        printf '%s=%s\n' \
            KAKAO_MAP_REST_API_KEY "$KAKAO_MAP_REST_API_KEY" \
            NAVER_DIRECTIONS_CLIENT_ID "$NAVER_DIRECTIONS_CLIENT_ID" \
            NAVER_DIRECTIONS_CLIENT_SECRET "$NAVER_DIRECTIONS_CLIENT_SECRET" > "$keys_file"
    )
    printf '길찾기 키를 %s에 저장했습니다.\n' "$keys_file"
    exit
fi

if [[ "$(uname -s)" == Darwin ]]; then
    if command -v brew >/dev/null && [[ -x "$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home/bin/java" ]]; then
        export JAVA_HOME="$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home"
    elif java17_dir="$(/usr/libexec/java_home -v 17 2>/dev/null)"; then
        export JAVA_HOME="$java17_dir"
    fi
fi

export KAKAO_MAP_REST_API_KEY

if [[ "$mode" == --firebase ]]; then
    export SERVER_ADDRESS=127.0.0.1
    exec ./gradlew bootRun
fi

# The existing local-only demo profile starts without a Firebase service account.
export AI_DEMO_ENABLED=true
export AI_RAG_MODE=fixture
export AI_DEMO_TOKEN="$(openssl rand -hex 24)"
export AI_REQUEST_HMAC_KEY="$(openssl rand -hex 32)"
demo_dir="$(mktemp -d "${TMPDIR:-/tmp}/doggabi-directions.XXXXXX")"
export AI_DEMO_DB_PATH="$demo_dir/directions.db"
trap 'rm -rf -- "$demo_dir"' EXIT

./gradlew bootRun --args='--spring.profiles.active=local,ai-demo'
