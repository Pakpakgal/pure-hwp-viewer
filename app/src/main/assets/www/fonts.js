/**
 * HWP/HWPX 폰트 매핑 및 사용자 로컬 폰트(.ttf/.otf) 로더
 *
 * 1) 앱에 내장된 OFL 한글 폰트(나눔명조, 나눔고딕, 나눔고딕코딩)를
 *    한국 공문서에서 자주 쓰이는 HWP 폰트 이름에 별칭(@font-face)으로 매핑합니다.
 * 2) 사용자가 갤럭시 저장소에서 추가한 원본 폰트(.ttf/.otf)가 있으면
 *    OpenType name 테이블과 파일명을 분석해 우선 등록하여 100% 원본 폰트로 렌더링합니다.
 */

const SERIF_ALIASES = [
  'NanumMyeongjo', '나눔명조',
  '함초롬바탕', '함초롬바탕 확장', '함초롬바탕 확장B', 'HCR Batang', 'HCR Batang Ext',
  '바탕', '바탕체', 'Batang', 'BatangChe',
  '신명조', 'HY신명조', '휴먼명조', '한컴바탕', 'Hancom Batang', '한컴 윤체B',
  '명조', '새명조', '중명조', '태명조', '견명조', 'HY견명조', 'HY중명조',
  '궁서', '궁서체', 'Gungsuh', 'GungsuhChe',
  'KoPub바탕체', 'KoPub바탕체 Light', 'KoPub바탕체 Medium', 'KoPub바탕체 Bold',
  'KoPubWorld바탕체', 'KoPubWorld바탕체_Pro',
  'Noto Serif KR', '본명조', 'Source Han Serif K', '맑은명조',
  'serif'
];

const SANS_ALIASES = [
  'NanumGothic', '나눔고딕', '나눔바른고딕', 'NanumBarunGothic', '나눔스퀘어', 'NanumSquare',
  '함초롬돋움', '함초롬돋움 확장', 'HCR Dotum', 'HCR Dotum Ext',
  '돋움', '돋움체', 'Dotum', 'DotumChe',
  '굴림', '굴림체', 'Gulim', 'GulimChe', '새굴림',
  '맑은 고딕', '맑은고딕', 'Malgun Gothic',
  '휴먼고딕', '휴먼엑스포', '휴먼편지체', '휴먼매직체', '휴먼둥근헤드라인',
  'HY견고딕', 'HY중고딕', 'HY헤드라인M', 'HY울릉도M', 'HY그래픽M', 'HY나무M',
  '한컴돋움', 'Hancom Dotum', '한컴 고딕', 'Hancom Gothic', '한컴 말랑말랑',
  'KoPub돋움체', 'KoPub돋움체 Light', 'KoPub돋움체 Medium', 'KoPub돋움체 Bold',
  'KoPubWorld돋움체', 'KoPubWorld돋움체_Pro',
  'Noto Sans KR', '본고딕', 'Source Han Sans K', 'Pretendard',
  '고딕', '중고딕', '견고딕', '윤고딕', '산돌고딕', '헤드라인',
  'Arial', 'Helvetica', 'Calibri', 'Segoe UI',
  'sans-serif'
];

const MONO_ALIASES = [
  'NanumGothicCoding', '나눔고딕코딩',
  'D2Coding', 'Consolas', 'Courier New', 'Lucida Console', 'monospace'
];

// 대표적인 윈도우/한컴 폰트 파일명 → HWP 폰트 패밀리 자동 매핑
const KNOWN_FILENAME_MAP = [
  { match: /malgunbd/i, families: ['맑은 고딕', 'Malgun Gothic'], weight: '700' },
  { match: /malgunsl/i, families: ['맑은 고딕', 'Malgun Gothic'], weight: '300' },
  { match: /malgun/i, families: ['맑은 고딕', 'Malgun Gothic'], weight: '400' },
  { match: /hcrbatang.*bold|hanbatangb/i, families: ['함초롬바탕', 'HCR Batang', '한컴바탕'], weight: '700' },
  { match: /hcrbatang|hanbatang/i, families: ['함초롬바탕', 'HCR Batang', '한컴바탕'], weight: '400' },
  { match: /hcrdotum.*bold|handotumb/i, families: ['함초롬돋움', 'HCR Dotum', '한컴돋움'], weight: '700' },
  { match: /hcrdotum|handotumb?/i, families: ['함초롬돋움', 'HCR Dotum', '한컴돋움'], weight: '400' },
  { match: /batang/i, families: ['바탕', '바탕체', 'Batang', 'BatangChe'], weight: '400' },
  { match: /gulim/i, families: ['굴림', '굴림체', 'Gulim', 'GulimChe'], weight: '400' },
  { match: /dotum/i, families: ['돋움', '돋움체', 'Dotum', 'DotumChe'], weight: '400' },
  { match: /gungsuh/i, families: ['궁서', '궁서체', 'Gungsuh', 'GungsuhChe'], weight: '400' },
  { match: /hmfmold|h2mjre|myeongjo/i, families: ['휴먼명조', '신명조', 'HY신명조'], weight: '400' },
  { match: /h2gtr|gothic/i, families: ['HY견고딕', 'HY중고딕', '휴먼고딕'], weight: '400' },
];

export const bundledFontFamilies = new Set([
  ...SERIF_ALIASES,
  ...SANS_ALIASES,
  ...MONO_ALIASES,
].map(normalizeFamily));

export const userLoadedFontFamilies = new Set();

const registeredFallbackFaces = [];
const registeredUserFaces = [];

export function normalizeFamily(name) {
  return String(name || '').replace(/^['"]+|['"]+$/g, '').trim().toLowerCase();
}

/**
 * TTF/OTF 바이너리의 OpenType `name` 테이블에서 폰트 패밀리명(한국어/영문)을 추출합니다.
 */
function parseFontFamilyNames(arrayBuffer) {
  const names = new Set();
  try {
    const view = new DataView(arrayBuffer);
    if (view.byteLength < 12) return [];
    const numTables = view.getUint16(4, false);
    let nameTableOffset = 0;

    for (let i = 0; i < numTables; i++) {
      const entryOffset = 12 + i * 16;
      if (entryOffset + 16 > view.byteLength) break;
      const tag = String.fromCharCode(
        view.getUint8(entryOffset),
        view.getUint8(entryOffset + 1),
        view.getUint8(entryOffset + 2),
        view.getUint8(entryOffset + 3)
      );
      if (tag === 'name') {
        nameTableOffset = view.getUint32(entryOffset + 8, false);
        break;
      }
    }

    if (!nameTableOffset || nameTableOffset + 6 > view.byteLength) return [];
    const count = view.getUint16(nameTableOffset + 2, false);
    const stringOffset = nameTableOffset + view.getUint16(nameTableOffset + 4, false);

    for (let i = 0; i < count; i++) {
      const recOffset = nameTableOffset + 6 + i * 12;
      if (recOffset + 12 > view.byteLength) break;
      const platformID = view.getUint16(recOffset, false);
      const nameID = view.getUint16(recOffset + 6, false);
      // Name ID 1 = Font Family, 16 = Typographic Family
      if (nameID !== 1 && nameID !== 16) continue;

      const length = view.getUint16(recOffset + 8, false);
      const offset = view.getUint16(recOffset + 10, false);
      const start = stringOffset + offset;
      if (start + length > view.byteLength) continue;

      if (platformID === 3 || platformID === 0) {
        // UTF-16BE
        let str = '';
        for (let j = 0; j + 1 < length; j += 2) {
          str += String.fromCharCode(view.getUint16(start + j, false));
        }
        if (str.trim()) names.add(str.trim());
      } else if (platformID === 1) {
        // Mac Roman (ASCII subset)
        let str = '';
        for (let j = 0; j < length; j++) {
          const b = view.getUint8(start + j);
          if (b >= 32 && b < 127) str += String.fromCharCode(b);
        }
        if (str.trim()) names.add(str.trim());
      }
    }
  } catch (err) {
    console.warn('Font name table parse failed:', err);
  }
  return Array.from(names);
}

function guessWeightFromFilename(filename) {
  if (/bold|bd|_b\.|-b\./i.test(filename)) return '700';
  if (/light|lt|_l\./i.test(filename)) return '300';
  if (/medium|md/i.test(filename)) return '500';
  return '400';
}

function clearFaces(list) {
  for (const face of list) {
    try {
      document.fonts.delete(face);
    } catch (_) {}
  }
  list.length = 0;
}

/**
 * 내장 OFL 폰트를 모든 HWP 별칭에 등록하고, 사용자 폰트가 있으면 덮어씌웁니다.
 */
export async function loadAllFonts() {
  // 1) 사용자 폰트 목록 조회 (AndroidBridge가 있을 때)
  let userFonts = [];
  if (window.AndroidBridge && typeof window.AndroidBridge.listUserFonts === 'function') {
    try {
      userFonts = JSON.parse(window.AndroidBridge.listUserFonts() || '[]');
    } catch (e) {
      console.warn('Failed to list user fonts:', e);
    }
  }

  // 기존 등록 초기화
  clearFaces(registeredFallbackFaces);
  clearFaces(registeredUserFaces);
  userLoadedFontFamilies.clear();

  // 2) 사용자 폰트 먼저 파싱하여 어떤 family들을 덮어쓸지 파악
  const userFontTasks = [];
  for (const item of userFonts) {
    try {
      const resp = await fetch(item.url);
      if (!resp.ok) continue;
      const buf = await resp.arrayBuffer();
      const parsedNames = parseFontFamilyNames(buf);
      const families = new Set(parsedNames);

      // 파일명 기반 추가 매핑
      const baseName = item.filename.replace(/\.[^.]+$/, '');
      families.add(baseName);

      let weight = guessWeightFromFilename(item.filename);
      for (const rule of KNOWN_FILENAME_MAP) {
        if (rule.match.test(item.filename)) {
          rule.families.forEach(f => families.add(f));
          weight = rule.weight;
          break;
        }
      }

      for (const fam of families) {
        userLoadedFontFamilies.add(normalizeFamily(fam));
        userFontTasks.push({ family: fam, buf, weight });
      }
    } catch (e) {
      console.warn('User font load error:', item.filename, e);
    }
  }

  // 3) 내장 OFL 폴백 폰트 등록 (사용자 폰트가 이미 덮어쓴 패밀리는 건너뜀)
  const loadBundledBuffer = async (url) => {
    const res = await fetch(url);
    if (!res.ok) throw new Error(`Font fetch failed: ${url}`);
    return res.arrayBuffer();
  };

  try {
    const [gothicReg, gothicBold, myeongjoReg, myeongjoBold, codingReg] = await Promise.all([
      loadBundledBuffer('./fonts/NanumGothic-Regular.ttf'),
      loadBundledBuffer('./fonts/NanumGothic-Bold.ttf'),
      loadBundledBuffer('./fonts/NanumMyeongjo-Regular.ttf'),
      loadBundledBuffer('./fonts/NanumMyeongjo-Bold.ttf'),
      loadBundledBuffer('./fonts/NanumGothicCoding-Regular.ttf'),
    ]);

    const registerAliasGroup = async (aliases, regBuf, boldBuf) => {
      const promises = [];
      for (const fam of aliases) {
        if (userLoadedFontFamilies.has(normalizeFamily(fam))) continue;
        const regFace = new FontFace(fam, regBuf, { weight: '400', style: 'normal' });
        promises.push(
          regFace.load().then(f => {
            document.fonts.add(f);
            registeredFallbackFaces.push(f);
          }).catch(() => {})
        );
        if (boldBuf) {
          const boldFace = new FontFace(fam, boldBuf, { weight: '700', style: 'normal' });
          promises.push(
            boldFace.load().then(f => {
              document.fonts.add(f);
              registeredFallbackFaces.push(f);
            }).catch(() => {})
          );
        }
      }
      await Promise.all(promises);
    };

    await Promise.all([
      registerAliasGroup(SERIF_ALIASES, myeongjoReg, myeongjoBold),
      registerAliasGroup(SANS_ALIASES, gothicReg, gothicBold),
      registerAliasGroup(MONO_ALIASES, codingReg, null),
    ]);
  } catch (e) {
    console.warn('Bundled fonts load warning:', e);
  }

  // 4) 사용자 폰트 실제 등록
  await Promise.all(
    userFontTasks.map(async ({ family, buf, weight }) => {
      try {
        const face = new FontFace(family, buf, { weight, style: 'normal' });
        const loaded = await face.load();
        document.fonts.add(loaded);
        registeredUserFaces.push(loaded);
      } catch (e) {
        console.warn('Failed to register user FontFace:', family, e);
      }
    })
  );

  await document.fonts.ready;
  return userFonts;
}
