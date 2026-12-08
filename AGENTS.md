# Playmate 작업 안내

작업을 시작할 때 [PROJECT_HANDOFF.md](PROJECT_HANDOFF.md)를 먼저 읽는다. 빌드와 Firebase 초기 설정은 [DRIVEMUSIC-MIGRATION.md](DRIVEMUSIC-MIGRATION.md), 상위 SimpMusic 구조는 [CLAUDE.md](CLAUDE.md)를 참고한다.

- 개발 브랜치는 `codex/drivemusic`이며 `test/drivemusic-device`에서 시작했다. `main`, 테스트 브랜치, 백업 브랜치를 보존한다.
- 앱 표시명은 **Playmate**다. DriveMusic 저장소, 패키지 ID, Firebase 프로젝트 및 DB 이름을 유지한다.
- 기존에 검증한 재생·신청 동작을 보존하고 빌드와 테스트를 진행한다. 사소한 기술 판단은 직접 처리하고, 사용자 선택이 필요한 경우 선택지를 제시한다.
- 홈·라이브러리·참여 QR 화면은 확정 디자인 E2를 따른다(PROJECT_HANDOFF.md 참고). 디자인을 바꾸려면 먼저 사용자 확인을 받는다.
- 작업 결과에는 개발 완료·미완료 상태, 수행한 테스트, 남은 실기기 테스트 순서와 해당할 경우 APK 설치 방법을 적는다.
