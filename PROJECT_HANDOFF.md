# Playmate 프로젝트 인수인계

기준일 2026-12-01. **Playmate는 Android 호스트 휴대전화로 음악을 재생하고, 동승자가 QR로 웹에 접속해 곡을 신청하는 앱이다.** 원래 이름은 DriveMusic이며 기존 이름은 저장소와 Firebase 프로젝트에서 계속 사용한다.

## 개발 배경과 요구사항

- SimpMusic 기반의 음악 검색과 재생을 유지하면서 호스트에게 필요한 기능만 홈과 설정에 노출한다. Metrolist 시절 코드는 `origin/backup/metrolist-before-simpmusic-2026-11-28`에 보존돼 있다.
- 처음 실행하면 YouTube Music 계정부터 연결하고 Firebase 호스트 계정을 연결한다. 오류는 이해하기 쉬운 안내로 표시한다. 이후에는 세션을 재사용해 반복 로그인 부담을 줄인다.
- 게스트는 앱 설치 없이 참여한다. Firebase를 통해 호스트에게 검색과 신청을 전달한다. 게스트 웹에서 직접 YouTube Music API를 쓰는 방향 대신 기존 방식의 검색 속도를 개선하기로 했다.
- 호스트 UID당 활성 방은 하나, 방의 게스트 정원은 **12자리**다. 같은 브라우저에서 Firebase 익명 UID를 재사용해 계정이 반복 생성되는 빈도를 줄인다.
- 사용자가 승인한 화면을 적용한다. 초기 앱 화면에서는 설정으로 들어가지 않고 연결할 수 있어야 하며, 홈에서 활성 방의 QR을 바로 볼 수 있어야 한다.

## 현재 코드 및 검증 범위

| 항목 | 상태와 동작 |
| --- | --- |
| Android 첫 실행과 자동 연결 | 구현. YouTube 로그인 후 Firebase 호스트 연결. Firebase 갱신 토큰은 Android Keystore로 보호하며 Firebase 비밀번호는 저장하지 않는다. |
| Android 호스트 제어 | 구현. 현재 곡, 음질 등급, 이전·재생·다음, 신청 대기열·비우기, 설정을 제공하고 하단 버튼으로 홈·라이브러리·참여 QR을 전환한다(E2 디자인, 실기기 확인 전). |
| 방 수와 QR | 구현. `activeRoomIds/{uid}`에서 현재 방을 찾고 유효하면 재사용한다. 만료된 방은 다음 방 생성 시 원자적으로 교체하며 QR이 바뀐다. 명시적으로 닫으면 방과 인덱스를 삭제한다. 음악이 재생되는 동안 만료 시각을 40분 뒤로 계속 연장하고, 재생이 멈춘 시점부터 40분 뒤에 만료된다. 연장에는 변경된 database 규칙 배포가 필요하다. |
| 게스트 웹 | 구현. Firebase Hosting의 QR 링크를 열어 참여한다. 하단 탭 **검색·라이브러리·대기열**로 나뉜다. 같은 브라우저와 Hosting 출처에서 익명 UID를 재사용하고 토큰을 갱신한다. 탭 복귀와 브라우저 재시작은 실기기에서 추가 확인한다. |
| 게스트 대기열 편집·미리듣기 | 구현, 2026-12-08 배포·설치 완료, 실기기 확인 전. 검색 결과의 **미리듣기**는 `youtube-nocookie.com` 임베드를 연다(임베드를 막은 곡은 재생되지 않음). 참여자는 누구나 대기 중인 곡을 **제거**하거나 ≡ 를 끌어 순서를 바꿀 수 있고, 재생 중인 첫 곡은 고정이다. 대기열은 `{key,title}`로 게시하며 요청 종류 `remove`·`move`를 쓴다. 참여자당 요청 한도는 2000회다. **database 규칙을 먼저 배포한 뒤** 새 APK와 Hosting을 적용한다. |
| 게스트 라이브러리 | 구현, 2026-12-08에 database 규칙·Hosting 배포와 APK 설치 완료, 사용자가 참가자 화면 동작을 확인. 참여자가 YouTube Music 공개 플레이리스트를 검색(첫 검색어 "드라이브", 최대 12개)하고, 열면 곡을 12곡씩(**더 보기**) 보며 미리듣기·신청한다. 수록곡은 첫 페이지만이다. 호스트 앱이 요청 `playlists`·`tracks`에 응답한다. 참여자 화면의 인기곡 기능은 뺐다. 로컬 가짜 데이터로 화면을 확인했고 웹 테스트 7개, 규칙 검사 63개, Android debug 빌드와 JVM 테스트를 통과했다. database 규칙 → APK → Hosting 순서로 적용한다. Hosting은 `Cache-Control: no-cache`와 `?v=3` 자산 주소로 이전 화면이 남지 않게 한다. |
| 게스트 음질 뱃지 | 구현, 2026-12-08 database 규칙·Hosting 배포와 APK 설치 완료, 실기기 확인 전. 검색·라이브러리 곡은 곡 종류(`videoType`: 공식 음원/영상)로 **예상**한 "Premium 고음질 예상"·"일반 음질 예상"을 점선으로 표시하고, 모르면 표시하지 않는다. 대기열은 재생 중인 곡의 실제 포맷과, 호스트 앱이 대기 곡을 하나씩 게스트 재생 경로로 조회한 결과를 채운 뱃지로 표시한다(조회 중 "음질 확인 중", 실패하면 없음). 호스트가 직접 담은 곡도 같은 방식으로 확인한다. 응답 곡과 대기열 항목에 `quality` 필드가 추가되어 database 규칙을 먼저 배포해야 한다. 웹 테스트 8개, 규칙 검사 66개, Android debug 빌드와 JVM 테스트를 통과했다. |
| 대기열에 모두 추가 | 구현, 2026-12-08 database 규칙·Hosting 배포와 APK 설치 완료, 사용자가 동작을 확인. 호스트 라이브러리와 참가자 라이브러리에서 플레이리스트의 첫 페이지 곡을 대기열 빈자리(최대 30곡)만큼 추가한다. 참가자는 요청 `addall`(플레이리스트 ID)을 쓰므로 database 규칙을 먼저 배포한다. 버튼을 누르면 눌림 효과와 결과를 버튼에 표시한다. 참가자에게 게시하는 대기열은 앞의 12곡이다. |
| Premium 재생 | 호스트가 같은 YouTube 계정의 활성 Premium 상태를 직접 확인한다. 게스트 곡은 Opus itag 774, AAC itag 141 순으로 고르고, 둘 다 없는 영상은 일반 음질(251·140·250·249·139 순)로 재생한다(2026-12-08 변경). 호스트가 Playmate 대기열에 담은 곡도 앱 음질 설정과 캐시를 쓰지 않고 게스트와 같은 경로로 최고 음질을 재생한다(2026-12-08, 다운로드한 곡·라이브·로그아웃 상태는 기존 경로). 이 경로의 곡은 캐시, 최근 재생 위치, YouTube 시청 기록, 음량 정규화, Cast를 쓰지 않는다. 대기열 밖의 직접 재생은 SimpMusic의 기존 경로를 쓴다. |
| 검색 성능 | 구현. 호스트에서 첫 페이지의 제한된 결과를 반환하고, 웹 응답 폴링을 짧게 시작해 점진적으로 늘린다. |
| 데이터 정리 | 호스트가 종료하거나 만료 방을 교체할 때 관리 대상 방을 정리한다. 기존 테스트 방 및 기존 익명 Authentication 계정의 일괄 삭제는 수행하지 않았다. 앱 강제 종료 뒤 방은 서버에서 만료될 때 입장이 막히며, 이전 앱이 남긴 방은 별도 정리가 필요할 수 있다. |
| iPhone 게스트 | QR을 Safari에서 여는 웹 경로를 사용한다. 백그라운드 복귀를 포함한 최신 버전의 iPhone 실기기 검증은 남아 있다. |
| iOS 호스트 | 미착수. iOS 대상이 주석 처리되어 있으며 `DriveRoomPanel.ios.kt`는 빈 구현이다. macOS/Xcode 빌드, 계정 보관, 방 연결·QR, 로그인·재생과 백그라운드 오디오 포팅 및 실기기 검증이 필요하다. 개인 테스트는 Xcode 직접 설치, 테스터 배포는 TestFlight로 계획할 수 있다. |

사용자가 과거 실기기에서 방 생성과 곡 재생을 확인했다. Opus itag 774, 284 kbps, 48 kHz 표시도 확인했다. 최근 방·게스트 변경에서 웹 테스트 5개와 Firebase 규칙 검사 40개를 통과했고, 이후 상단 QR UI 변경에서 Android debug 빌드와 JVM 테스트를 통과했다. 2026-12-08에 database 규칙과 Hosting을 운영 프로젝트에 배포했고, 배포본이 저장소와 같은 것을 확인했다. 실기기 확인은 남아 있다.

## 확정 디자인 E2 (2026-12-08 반영)

사용자가 시안 비교 후 E2를 확정했다. 이전의 `docs/playmate-library-preview.png` 시안은 대체됐다.

1. 홈: 위에 참여 인원 칩("N명 참여 중")과 설정, 작은 앨범 아트와 곡 정보·음질 등급, 진행 막대, 이전·재생·다음, 신청곡 목록. 홈의 직접 검색 버튼은 제거했다.
2. 하단에 떠 있는 버튼으로 홈·라이브러리·참여 QR을 전환한다. 전환해도 재생과 방 연결은 유지된다.
3. 항상 어두운 화면이며 배경색은 앨범 아트를 따른다.
4. 음질은 숫자 없이 "Premium 고음질"(itag 774·141), "일반 음질"(251·140), "저음질"(그 아래) 세 단계로 호스트와 참가자 화면에서 똑같이 표시한다(`DriveAudioQuality.kt`).
5. 라이브러리는 YouTube Music 공개 플레이리스트를 검색한다. 첫 검색어는 "드라이브"다. 곡을 누르거나 "대기열에 모두 담기"를 누르면 신청 대기열 뒤에 추가한다(대기열 최대 30곡, 수록곡은 첫 페이지만).

## 코드 위치와 실행 방법

- 호스트 화면과 플랫폼 진입점은 `composeApp/src/{commonMain,androidMain}/kotlin/com/maxrave/simpmusic/ui/screen/home/`에 있다. Android의 `DriveRoomViewModel.kt`는 요청 폴링, `DriveFirebase.kt`는 방과 인증 REST 통신, `DriveRoomCredentials.kt`는 저장된 인증 정보를 담당한다.
- 재생과 큐는 `SharedViewModel.kt`, `DrivePlaybackEvents.kt`, 고정 Core 서브모듈에 적용되는 `patches/drivemusic-*.patch`를 본다. Core를 새로 받으면 패치를 한 번 적용한다.
- 게스트 웹과 방 테스트는 `firebase/public/`, `firebase/test/`에 있다. `firebase/database.rules.json`은 호스트 권한, 방 인덱스와 12개 슬롯의 경계를 적용한다.
- JDK 21, Android SDK 37.2와 재귀 서브모듈을 준비한다. 새 체크아웃에서 `git -C core apply ../patches/drivemusic-guest-audio.patch ../patches/drivemusic-guest-search.patch ../patches/drivemusic-premium-audio.patch`를 적용한다.
- `drivemusic-premium-audio.patch`: 추출 도구가 거절하는 Music Premium 전용 곡은 로그인한 웹 플레이어 응답의 암호를 직접 풀어 오디오 주소를 만든다. YouTube 요청 헤더(쿠키 포함)를 기기 로그에 남기던 기록도 끈다. 2026-12-08 Galaxy S22+에서 itag 774 해석을 확인했다.
- Windows 빌드는 `.\gradlew.bat --no-daemon :androidApp:assembleDebug :composeApp:jvmTest`를 사용한다. 범용 APK의 기본 경로는 `androidApp/build/outputs/apk/debug/androidApp-universal-debug.apk`다. 같은 서명의 APK로 업데이트하면 기존 앱 데이터를 유지할 수 있다. GitHub Actions의 DriveMusic migration check에서도 디버그 APK를 만든다.
- 웹은 `node --test firebase/test/*.test.mjs`로 확인한다. Realtime Database 에뮬레이터를 `127.0.0.1:19000`에 띄우고 `node firebase/test/rules.mjs`를 실행한다. 테스트는 데모 프로젝트를 사용한다.
- 운영 Firebase 프로젝트 ID는 `drivemusic-bb1f7`이다. 이메일/비밀번호 및 익명 인증을 켜고 `hosts/{호스트 UID}`에 불리언 `true`를 둔다. Firebase 호스트 계정과 YouTube 로그인은 별개로 관리한다. Firebase 호스트 계정을 바꾸면 새 UID를 허용 목록에 추가한다.
- Firebase 변경이 있을 때 `firebase deploy --only database,hosting --project drivemusic-bb1f7`를 사용한다. 배포 전에 대상 프로젝트와 규칙을 확인한다. 이전 Firebase CLI 경로 문제는 파일 이동 후 발생한 로컬 설치 문제로, 앱 변경과 별개다.

## 다음 기기 검증 순서

1. 최신 Firebase 규칙과 Hosting을 적용하고 Android 호스트에 최신 APK를 업데이트한다. 기존 앱 데이터가 있는 기기에서 YouTube와 Firebase 로그인 유지 여부를 먼저 확인한다.
2. 방을 열고 QR을 기록한다. **방 닫기**를 누르지 않은 상태에서 앱을 종료하고 다시 열어 동일 QR이 나오는지 확인한다. 명시적으로 닫고 새로 열면 새 QR이 나오고 이전 링크는 입장이 막혀야 한다.
3. 두 번째 휴대전화로 QR을 열어 검색, 신청, 대기열 표시, 신청 순서 재생을 확인한다. 게임 등 다른 앱을 몇 분 사용한 뒤 기존 브라우저 탭으로 돌아와 새 QR 스캔 없이 다시 신청할 수 있는지 본다. 같은 브라우저로 새 방에 입장해 익명 UID 재사용을 확인한다.
4. 차량 Bluetooth와 화면 잠금 상태에서 재생, 일시정지, 다음 곡, 대기열 비우기와 음질 표시를 확인한다. 고음질이 없는 신청곡이 일반 음질로 재생되는지도 확인한다.
5. E2 화면을 확인한다. 홈·라이브러리·참여 QR 전환 중 재생 유지, 실제 공개 플레이리스트 조회와 담기, 음질 표시, 앨범 색 배경, 작은 화면과 가로 화면 배치를 검증한다.
