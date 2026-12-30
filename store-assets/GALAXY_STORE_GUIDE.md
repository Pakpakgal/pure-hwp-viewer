# 삼성 갤럭시 스토어 제출 가이드 (엄마HWP뷰어)

삼성 갤럭시 스토어(Samsung Galaxy Store)에 **무료**로 등록하면, 갤럭시 폰에서 보안 경고(Play 프로텍트 · 보안 위험 자동 차단) 없이 **100% 인증된 앱**으로 바로 설치·자동 업데이트할 수 있습니다.

---

## 1. 준비된 파일 (모두 생성 완료)
1. **제출용 APK (권한 0개 · 완전 오프라인)**:
   - GitHub Releases에서 **`MomHWPViewer-v1.2.0-GalaxyStore.apk`** 다운로드
   - 링크: https://github.com/Pakpakgal/pure-hwp-viewer/releases/tag/v1.2.0
2. **앱 아이콘 (`512 × 512 px`, PNG)**:
   - `store-assets/icon-512.png`
3. **스크린샷 4장 (`1080 × 1920 px`, PNG)**:
   - `store-assets/screenshot-1.png` (홈 화면)
   - `store-assets/screenshot-2.png` (한글 문서 열람)
   - `store-assets/screenshot-3.png` (톡방에 공유 — 고화질 PNG · 페이지 선택)
   - `store-assets/screenshot-4.png` (본문 검색 · 폰트 설정 · PDF 저장)
4. **개인정보처리방침 URL (GitHub Pages)**:
   - https://pakpakgal.github.io/pure-hwp-viewer/privacy-policy.html

---

## 2. 갤럭시 스토어 Seller Portal 제출 절차 (약 5분)
1. **Samsung Galaxy Store Seller Portal** 접속 후 삼성 계정으로 로그인:
   - https://seller.samsungapps.com
2. 무료 개발자 등록이 처음이라면 개인 판매자(Private Seller — 무료)로 가입 완료.
3. **앱 추가 (Add New App)** 클릭 → **Android** 선택 → **기본 언어: 한국어**.
4. **App Information (앱 정보)** 입력 (아래 텍스트 그대로 복사):
   - **앱 이름 (한국어)**: `엄마HWP뷰어`
   - **앱 이름 (영어, 선택)**: `Mom HWP Viewer`
   - **카테고리**: `생산성 (Productivity)` 또는 `유틸리티 (Utilities)`
   - **연령 등급**: `전체 이용가 (All Ages)`
   - **가격**: `무료 (Free)`
   - **개인정보처리방침 URL**: `https://pakpakgal.github.io/pure-hwp-viewer/privacy-policy.html`
   - **오픈소스 / 지원 URL**: `https://github.com/Pakpakgal/pure-hwp-viewer`
   - **짧은 설명**:
     ```
     광고·편집 없이 한글(.hwp, .hwpx) 문서를 원본 그대로 보고 톡방에 공유하는 가벼운 뷰어
     ```
   - **상세 설명**:
     ```
     엄마HWP뷰어는 광고, 회원가입, 복잡한 편집 메뉴 없이 한글(.hwp, .hwpx) 문서를 가볍고 깔끔하게 열어볼 수 있는 오픈소스 읽기 전용 뷰어입니다.

     [주요 기능]
     • 카카오톡·내 파일에서 한글 파일을 누르면 바로 열림
     • 내장 한글 폰트(나눔명조·나눔고딕) 자동 매핑 + 사용자 폰트(.ttf/.otf) 추가 지원으로 서식·폰트 깨짐 최소화
     • 톡방에 공유: 원하는 페이지만 선택해 손실 없는 고화질 PNG로 앞번호부터 뒷번호까지 순서대로 카카오톡에 바로 공유
     • 본문 텍스트 검색 및 하이라이트 이동
     • PDF 저장 및 인쇄 지원
     • 100% 오프라인 동작 (외부 서버 전송 없음, 권한 요구 없음)
     ```
5. **Images (이미지)** 탭에서 `store-assets/icon-512.png` + `screenshot-1.png` ~ `screenshot-4.png` 업로드.
6. **Binary (바이너리)** 탭에서 **`MomHWPViewer-v1.2.0-GalaxyStore.apk`** 업로드.
7. **Submit (심사 제출)** 클릭! (보통 2~5영업일 내 승인되며, 승인 후 갤럭시 스토어에서 `엄마HWP뷰어`를 검색하거나 공유 링크로 바로 설치할 수 있습니다.)
