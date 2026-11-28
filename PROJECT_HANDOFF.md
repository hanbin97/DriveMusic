# DriveMusic — 개발 인수인계
## 목표 및 확정 요구사항
개인 차량용 Android 음악 신청 앱. 호스트 스마트폰만 YouTube Music Premium 계정에 로그인하고 Bluetooth로 차량에 음악을 출력한다. 동승자는 각자의 4G/5G 또는 Wi-Fi로 QR 링크를 열어 브라우저에서 곡 검색, 추천 탐색, 신청을 한다. 게스트 앱 설치/사용자 로그인 불필요(내부 익명 인증 가능). 게스트 기기에서는 음악을 재생하지 않는다. 호스트 화면은 QR, 참여자 수, 현재 곡/실제 음질, 재생/일시정지/다음 곡, 신청 목록, 설정과 검색 중심. 호스트 추천 피드, 라이브러리 등은 숨기되 내부 코드는 가능한 보존. 게스트 화면에만 아티스트/곡 추천 및 인기곡 탐색. 한국어 UI. 호스트 화면을 띄운 채 백그라운드 재생도 유지. 접근성/UI 자동화 금지. 사용자별 자신의 Firebase 프로젝트와 Hosting 사용, 개발자 공용 서버 금지. 무료 사용량 범위 목표(비용 보장 불가), 오픈소스 GitHub Releases APK 배포, Play Store 불필요. Windows 11, Android Studio 미설치, Galaxy S22+ 및 S26 테스트 환경.

## 저장소 및 기준점
- https://github.com/hanbin97/DriveMusic
- 기준 브랜치 test/drivemusic-device, 마지막으로 확인된 SHA 6e8f4387593720844eff50cebf3c97bca3575de8. 실제 최신 HEAD 재확인.
- main 및 backup/metrolist-before-simpmusic-2026-11-28 보존. 마지막 확인 SHA d7b0eefa5533677f367743ea9f6e75d9fcad11f6.
- migration/simpmusic은 SimpMusic 전환 후보. Metrolist 기반 초기 커스텀 구현은 폐기 결정. 기존 앱 데이터 자동 이전 아님.
- Upstream https://github.com/maxrave-dev/SimpMusic (dev), core https://github.com/maxrave-dev/core, 마지막 확인 pinned SHA 36db877b583bd262f70d716bb5db81366c9dd256. recursive checkout 필요. 패키지 com.maxrave.simpmusic, debug suffix .dev.
- CI .github/workflows/drive-migration-check.yml: ubuntu-latest, JDK21, recursive submodules, ./gradlew --no-daemon androidApp:assembleDebug, upload androidApp/build/outputs/apk/**/*.apk. 명시적 SDK 설치는 tools 및 android-37-ext2 오류 발생하여 제거했고 runner 기본 SDK로 성공. 새 작업 브랜치에서도 workflow 실행되도록 조정.
- 마지막 성공 run https://github.com/hanbin97/DriveMusic/actions/runs/46177019791 ; artifact https://github.com/hanbin97/DriveMusic/actions/runs/46177019791/artifacts/15276158115 (만료 가능). arm64-v8a APK 사용.
- 기존 ChatGPT GitHub 쓰기 API 403으로 사용자가 직접 PowerShell push 및 웹 수정. Codex 권한 별도 확인.

## 실제 검증 이력 (사용자 보고, 자동 테스트와 구분)
- SimpMusic APK 빌드, Premium 로그인, 검색, 백그라운드 재생 정상. 한 곡 Info에서 itag 774, opus, bitrate 278303 확인. 전체 곡 또는 신청 경로의 Premium 음질을 증명하지 않음.
- Listen Together 임시 진입 버튼 추가, 두 기기 동시 재생 확인. 요구사항은 호스트만 재생이므로 최종 통신 수단으로 그대로 사용하지 않기로 결정.
- 간소화 홈 화면, 검색/재생 정상. 하단 네비게이션 및 임시 테스트 버튼 남아 있음.
- 직접 video ID 신청 테스트 dQw4w9WgXcQ 정상 재생, 추천곡 자동 재생 없음. 비로그인 상태에서 opus 65508 확인: Opus 자체는 Premium 증거 아님. 로그인 후 신청 경로 고음질 재검증 아직 안 함.
- 순차 큐 테스트 IDs dQw4w9WgXcQ, 9bZkp7q19f0, RgKAFK5djSk. 사용자 6개 항목 확인: 첫 곡 즉시 재생, 추가 신청이 현재 곡 중단하지 않음, 대기 수 증가, 첫 곡 종료 후 다음 곡, 마지막 곡 종료 후 정지, Stop and clear 정상. 기존 동작 보존.

## 실제 소스 탐색 지점
composeApp/src/commonMain/kotlin/com/maxrave/simpmusic/ 아래:
- viewModel/SharedViewModel.kt: playDriveRequest, driveQueue, driveStatus, stopDriveQueue (최신 구현 직접 확인), nowPlayingState, format, onUIEvent, mediaPlayerHandler.
- ui/navigation/graph/AppNavigationGraph.kt: HomeDestination 임시 ID 입력 및 큐 UI. App.kt bottomBar 숨기면 mini player도 숨겨질 수 있으므로 대체 컨트롤 제공.
- ui/screen/player/NowPlayingScreen.kt: 기존 Info 및 format.toAudioQualityLabel().
- ui/screen/home/ListenTogetherScreen.kt 및 viewModel/ListenTogetherViewModel.kt: 참고용.
- 기존 SearchScreen, SearchViewModel 및 검색 repository 재사용.
Core: domain/src/commonMain/kotlin/com/maxrave/domain/mediaservice/handler/MediaPlayerHandler.kt, domain/.../repository/StreamRepository.kt, data/src/commonMain/kotlin/com/maxrave/data/repository/StreamRepositoryImpl.kt, common/src/commonMain/kotlin/com/maxrave/common/Config.kt. 실제 경로/시그니처 재확인.

## 남은 구현 및 수용 기준
1. Premium 필수: 정상 사용자 로그인 및 entitlement 확인 가능한 경로 조사. High Opus itag 774 우선, High AAC 141 대체. 기존 Core는 다른 format으로 fallback 가능. 실제 URL 전달 전 fail closed, 캐시/다운로드/영상/muxed/live/다른 재생 경로 검사. Premium 여부 확인 불가 시 재생 차단 및 한국어 안내. 단순 bitrate/codec 또는 로그인만으로 가입을 단정하지 말 것. 고음질 없는 곡은 이유 표시 후 큐가 멈추지 않도록 정책 구현. 실제 format 표시. 서브모듈 변경은 재현 가능한 패치 또는 적법한 fork로 관리하고 CI에도 적용. reference quality preview는 fresh stream만 제한하며 미컴파일.
2. Firebase: 호스트 사용자 소유 프로젝트 설정, anonymous auth, RTDB, Hosting. 고엔트로피 방 ID, 호스트 권한, 방 종료/만료, 요청 유효성 및 길이 제한, 남용 방지, 중복/재접속/순서/동시성 처리, 테스트. 토큰/쿠키는 절대 게스트/DB로 보내지 않음. 비용 및 무료 플랜 한계 문서화. 외부 설정 전에도 emulator/가짜 transport로 검증.
3. 게스트 웹: QR 접속, 모바일 UI, 로그인 화면 없음, 검색 및 추천/인기곡, 신청 결과/대기열 표시. 검색은 기존 SimpMusic 검색을 호스트에 위임하는 방식 등 검토(확정 설계 아님). 요청 ID로 응답 매칭, timeout 및 남용 방지. 음원 스트리밍 금지. 기존 web prototype은 URL/ID와 제목 수동 입력뿐임.
4. 호스트: Firebase 방 생성/종료, QR 표시, 참여자 수, 실제 재생/대기열 연결, 한국어 오류 및 상태, 설정. 기존 queue의 진짜 종료 이벤트 사용, pause/buffering을 종료로 오인 금지. 임시 테스트 버튼/추천 피드 숨김. lifecycle 및 background 안정성.
5. 테스트: 단위/통합/보안 규칙 emulator, guest web, Android CI, 실패 수정 후 재실행. 실제 Premium 계정/폰/차량 테스트는 사용자 검증 필요. 신규 브랜치 APK 및 설정 문서, 변경점/미검증 사항 보고. main 변경 금지.

## reference 자료 주의 (저장소 내 drivemusic-handoff-reference)
동봉 ZIP은 이전 작업의 참고 자료이며 최종 소스가 아님. firebase/web-v1: 미배포, emulator 미검증, 만료/남용 방지 부족. host-v3: 독립 Kotlin 초안, 실제 SimpMusic 미연동, polling, 실패 시 FIFO 정체 가능. integration: staging, 설치 불가. quality-preview: fresh-stream guard만, 캐시/entitlement 미검증. device-test/queue-test: 이미 기준 브랜치에 적용한 스크립트로 재적용하지 말 것. 오래된 Metrolist 초안은 의도적으로 제외.
