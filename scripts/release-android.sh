#!/usr/bin/env bash
# 배포용 서명 AAB/APK를 CLI로 한 번에 만든다. (키 생성은 1회성 — 이 스크립트는 서명+빌드+검증만 한다)
#
# 사용법:
#   scripts/release-android.sh
#   AIROID_KEYSTORE=/path/x.jks AIROID_KEYSTORE_PASSWORD=... scripts/release-android.sh   # 키체인 대신 환경변수
#
# 비밀 정책: 키스토어는 저장소 밖(~/.android/keys)에 두고, 비밀번호는 macOS 키체인에서 읽는다.
# 스크린과 로그에 비밀번호를 출력하지 않는다. CI는 KEYSTORE_BASE64 계열을 쓴다(app/build.gradle.kts).
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

KEYSTORE="${AIROID_KEYSTORE:-$HOME/.android/keys/airoid-upload.jks}"
ALIAS="${AIROID_KEY_ALIAS:-upload}"
CERT="${KEYSTORE%.jks}.pem"
: "${JAVA_HOME:=/opt/homebrew/opt/openjdk@17}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"

[[ -f "$KEYSTORE" ]] || { echo "ERROR: 키스토어가 없습니다: $KEYSTORE" >&2; exit 1; }

if [[ -z "${AIROID_KEYSTORE_PASSWORD:-}" ]]; then
  if ! AIROID_KEYSTORE_PASSWORD="$(security find-generic-password -s com.airoid.upload.keystore -w 2>/dev/null)"; then
    echo "ERROR: 키체인에서 비밀번호를 읽지 못했습니다. 최초 1회 등록하세요:" >&2
    echo "  security add-generic-password -U -a airoid -s com.airoid.upload.keystore -w '<비밀번호>'" >&2
    exit 1
  fi
fi
export AIROID_KEYSTORE="$KEYSTORE"
export AIROID_KEYSTORE_PASSWORD
export AIROID_KEY_ALIAS="$ALIAS"
export AIROID_KEY_PASSWORD="${AIROID_KEY_PASSWORD:-$AIROID_KEYSTORE_PASSWORD}"

REV="$(git rev-parse --short HEAD)"
echo "== 빌드 시작 ($REV, 키스토어: $KEYSTORE, alias: $ALIAS)"
./gradlew :app:bundleRelease :app:assembleRelease --console=plain

AAB="app/build/outputs/bundle/release/app-release.aab"
APK="app/build/outputs/apk/release/app-release.apk"
[[ -f "$APK" ]] || APK="app/build/outputs/apk/release/app-release-unsigned.apk"

echo
echo "== 산출물"
for f in "$AAB" "$APK"; do
  printf '%s\t%s MB\n' "$f" "$(echo "scale=2; $(stat -f %z "$f")/1048576" | bc)"
done

echo
echo "== 서명 검증"
# grep -q는 매칭 직후 빠져나가 unzip에 SIGPIPE를 준다 → 파이프라인만 pipefail 없이 판정한다
if ! (set +o pipefail; unzip -l "$AAB" | grep -qE 'META-INF/[A-Z0-9_]+\.(RSA|EC|DSA)$'); then
  echo "ERROR: AAB에 서명 블록이 없습니다 (서명 설정 확인)" >&2
  exit 1
fi
jarsigner -verify "$AAB" | grep -iE 'jar verified|verified with warnings'
"$BT/apksigner" verify --verbose --print-certs "$APK" \
  | grep -E '^Verifies|Verified using v[12] scheme|Signer #1 certificate (DN|SHA-256)'
echo "업로드 키 인증서: ${CERT:-없음}"
[[ -f "$CERT" ]] && openssl x509 -in "$CERT" -noout -subject -enddate -fingerprint -sha256

echo
echo "== 버전"
"$BT/aapt" dump badging "$APK" | sed -n 1p
unzip -p "$AAB" base/manifest/AndroidManifest.xml | LC_ALL=C grep -aoE '[0-9]+\.[0-9]+\.[0-9]+' | sort -u | sed 's/^/AAB versionName: /'

if [[ "$APK" == *"-unsigned."* ]]; then
  echo
  echo "WARNING: APK가 무서명입니다 — 키스토어/비밀번호를 확인하세요." >&2
  exit 1
fi
