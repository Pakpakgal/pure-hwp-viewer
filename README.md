# PureHWP 뷰어 (Simple HWP Viewer for Android)

갤럭시(안드로이드)에서 광고·편집 기능·외부 서버 전송 없이 **한글(`.hwp`, `.hwpx`) 문서를 원본 그대로 가볍게 열람**할 수 있는 오픈소스 뷰어입니다.

## 주요 기능
- **순수 읽기 전용 뷰어**: HWP 5.0 및 HWPX 문서 열람 (`@rhwp/core` Rust + WebAssembly 엔진 기반)
- **카카오톡 / 내 파일 바로 열기**: 안드로이드 `ACTION_VIEW`·공유하기 연동으로 파일 터치 시 바로 열림
- **폰트 깨짐 방지 (2중 처리)**:
  - **내장 OFL 한글 폰트 자동 매핑**: 나눔명조·나눔고딕·나눔고딕코딩을 함초롬바탕/돋움, 맑은 고딕, 바탕, 굴림, 돋움, 신명조 등 주요 HWP 폰트 패밀리에 자동 매핑
  - **사용자 원본 폰트(`.ttf`, `.otf`) 추가 지원**: 우측 상단 `T` 버튼에서 PC에 있는 폰트 파일을 기기에 추가하면 OpenType 이름 테이블을 자동 인식해 100% 원본 폰트로 렌더링
- **본문 검색**: 문서 내 텍스트 검색, 하이라이트, 이전/다음 결과 바로 이동
- **PDF 저장 / 인쇄**: 안드로이드 기본 인쇄 프레임워크(`PrintManager`)를 통한 벡터 PDF 저장
- **완전 오프라인 동작**: 모든 문서 처리는 기기 내부에서 이루어지며 외부 통신이 없습니다.

## APK 다운로드 및 설치
1. 이 저장소의 **[Releases](../../releases/latest)** 페이지에서 최신 `.apk` 파일을 다운로드합니다.
2. 갤럭시에서 다운로드한 `.apk` 파일을 눌러 설치합니다. (출처를 알 수 없는 앱 설치 허용 필요)

## 로컬에서 빌드하기
```bash
# 1. @rhwp/core WASM 및 OFL 한글 폰트 다운로드
chmod +x scripts/fetch-assets.sh
./scripts/fetch-assets.sh

# 2. APK 빌드 (Gradle 8.10+, Android SDK 35, JDK 17 필요)
gradle assembleRelease
```

## 오픈소스 라이선스 및 크레딧
- 본 프로젝트는 **MIT License**로 배포됩니다.
- 문서 파싱 및 SVG 렌더링 엔진: [`@rhwp/core`](https://github.com/edwardkim/rhwp) (MIT License)
- 기본 내장 폴백 폰트: 나눔고딕, 나눔명조, 나눔고딕코딩 (SIL Open Font License 1.1)
- "한글", "한컴", "HWP", "HWPX"는 주식회사 한글과컴퓨터의 등록 상표이며, 본 프로젝트는 한글과컴퓨터와 무관한 독립 오픈소스입니다.
