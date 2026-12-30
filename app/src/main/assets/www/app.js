import init, { HwpDocument } from './rhwp/rhwp.js';
import { loadAllFonts, normalizeFamily, bundledFontFamilies, userLoadedFontFamilies } from './fonts.js';

// ① rhwp WASM 필수 텍스트 폭 측정 콜백 등록
let measureCtx = null;
let lastMeasureFont = '';
globalThis.measureTextWidth = (font, text) => {
  if (!measureCtx) {
    measureCtx = document.createElement('canvas').getContext('2d');
  }
  if (font !== lastMeasureFont) {
    measureCtx.font = font;
    lastMeasureFont = font;
  }
  return measureCtx.measureText(text).width;
};

// DOM 요소
const elTitle = document.getElementById('doc-title');
const elPageBadge = document.getElementById('page-indicator');
const elEmptyState = document.getElementById('empty-state');
const elPages = document.getElementById('pages');
const elStatus = document.getElementById('status-banner');
const elSearchBar = document.getElementById('search-bar');
const elSearchInput = document.getElementById('search-input');
const elSearchCount = document.getElementById('search-count');
const elZoomControls = document.getElementById('zoom-controls');
const elZoomFit = document.getElementById('btn-zoom-fit');
const elFontModal = document.getElementById('font-modal');
const elUserFontList = document.getElementById('user-font-list');
const elUserFontCount = document.getElementById('user-font-count');
const elDocFontSection = document.getElementById('doc-font-section');
const elDocFontList = document.getElementById('doc-font-list');
const elFallbackFileInput = document.getElementById('fallback-file-input');

const btnOpen = document.getElementById('btn-open');
const btnOpenHero = document.getElementById('btn-open-hero');
const btnSearchToggle = document.getElementById('btn-search-toggle');
const btnPdf = document.getElementById('btn-pdf');
const btnFonts = document.getElementById('btn-fonts');

// 앱 상태
let wasmReady = false;
let currentDoc = null;
let currentBytes = null;
let currentFileName = '';
let totalPages = 0;
let renderedPages = new Set();
let zoomScale = 1.0;
let basePageWidthPx = 0;
let userFontsCache = [];

// 검색 상태
let searchMatches = []; // { pageIndex, rectEl }
let currentMatchIdx = -1;

let statusTimer = null;
function showStatus(msg, autoHideMs = 0) {
  if (statusTimer) clearTimeout(statusTimer);
  elStatus.textContent = msg;
  elStatus.classList.remove('hidden');
  if (autoHideMs > 0) {
    statusTimer = setTimeout(() => elStatus.classList.add('hidden'), autoHideMs);
  }
}

function hideStatus() {
  if (statusTimer) clearTimeout(statusTimer);
  elStatus.classList.add('hidden');
}

async function bootstrap() {
  showStatus('엔진 및 폰트 준비 중...');
  try {
    const [, userFonts] = await Promise.all([
      init({ module_or_path: './rhwp/rhwp_bg.wasm' }),
      loadAllFonts(),
    ]);
    userFontsCache = userFonts;
    wasmReady = true;
    hideStatus();

    // Android 앱이 초기 Intent로 문서를 이미 대기시켜 두었다면 바로 열기
    if (window.AndroidBridge && typeof window.AndroidBridge.onViewerReady === 'function') {
      window.AndroidBridge.onViewerReady();
    }
  } catch (err) {
    console.error(err);
    showStatus(`초기화 오류: ${String(err)}`);
  }
}

/**
 * Uint8Array 바이트로부터 HWP/HWPX 문서를 파싱하고 화면에 렌더링합니다.
 */
async function openDocumentBytes(bytes, fileName) {
  if (!wasmReady) {
    showStatus('엔진 준비 중입니다. 잠시 후 다시 시도해주세요.', 2500);
    return;
  }

  showStatus('문서 불러오는 중...');
  clearSearchHighlights();
  closeSearchBar();

  // 이전 문서 메모리 해제
  if (currentDoc) {
    try { currentDoc.free(); } catch (_) {}
    currentDoc = null;
  }

  currentBytes = bytes;
  currentFileName = fileName || '문서.hwp';
  renderedPages.clear();

  // 레이아웃 계산 전 폰트 준비 보장
  await document.fonts.ready;

  try {
    currentDoc = new HwpDocument(bytes);
    totalPages = currentDoc.pageCount();
  } catch (err) {
    console.error(err);
    showStatus(`문서를 열 수 없습니다: ${String(err)}`, 4000);
    return;
  }

  elTitle.textContent = currentFileName;
  elPageBadge.textContent = `1 / ${totalPages}`;
  elPageBadge.classList.remove('hidden');
  btnSearchToggle.classList.remove('hidden');
  btnPdf.classList.remove('hidden');
  elZoomControls.classList.remove('hidden');
  elEmptyState.classList.add('hidden');
  elPages.classList.remove('hidden');

  // 화면 너비에 맞춤 초기화
  zoomScale = 1.0;
  basePageWidthPx = Math.min(window.innerWidth - 16, 860);
  updateZoomLabel();

  // 페이지 슬롯 생성
  elPages.replaceChildren();
  for (let i = 0; i < totalPages; i++) {
    const card = document.createElement('div');
    card.className = 'page-card';
    card.dataset.page = String(i);
    card.style.width = `${basePageWidthPx}px`;
    card.innerHTML = `<div class="page-placeholder">${i + 1}쪽 불러오는 중...</div>`;
    elPages.appendChild(card);
  }

  // 첫 3쪽 즉시 렌더링, 나머지는 프레임 단위로 부드럽게 점진 렌더링
  const immediateCount = Math.min(totalPages, 3);
  for (let i = 0; i < immediateCount; i++) {
    renderSinglePage(i);
  }
  hideStatus();

  if (totalPages > immediateCount) {
    let nextIdx = immediateCount;
    const renderBatch = () => {
      if (!currentDoc) return;
      const end = Math.min(nextIdx + 2, totalPages);
      for (let i = nextIdx; i < end; i++) {
        renderSinglePage(i);
      }
      nextIdx = end;
      if (nextIdx < totalPages) {
        requestAnimationFrame(renderBatch);
      }
    };
    requestAnimationFrame(renderBatch);
  }

  window.scrollTo({ top: 0, behavior: 'instant' });
}

function renderSinglePage(pageIdx) {
  if (!currentDoc || renderedPages.has(pageIdx)) return;
  const card = elPages.children[pageIdx];
  if (!card) return;

  try {
    const svgMarkup = currentDoc.renderPageSvg(pageIdx);
    card.innerHTML = svgMarkup;
    const svg = card.querySelector('svg');
    if (svg) {
      svg.setAttribute('preserveAspectRatio', 'xMidYMin meet');
      svg.style.width = '100%';
      svg.style.height = 'auto';
    }
    renderedPages.add(pageIdx);
  } catch (err) {
    card.innerHTML = `<div class="page-placeholder">${pageIdx + 1}쪽 렌더링 오류</div>`;
    console.warn(`Page ${pageIdx} render error:`, err);
  }
}

function ensureAllPagesRendered() {
  if (!currentDoc) return;
  for (let i = 0; i < totalPages; i++) {
    if (!renderedPages.has(i)) {
      renderSinglePage(i);
    }
  }
}

// 스크롤 시 현재 페이지 번호 업데이트
let scrollRaf = null;
window.addEventListener('scroll', () => {
  if (!totalPages || scrollRaf) return;
  scrollRaf = requestAnimationFrame(() => {
    scrollRaf = null;
    const midY = window.innerHeight * 0.35;
    let visiblePage = 1;
    for (let i = 0; i < elPages.children.length; i++) {
      const rect = elPages.children[i].getBoundingClientRect();
      if (rect.top <= midY && rect.bottom >= 60) {
        visiblePage = i + 1;
        break;
      }
    }
    elPageBadge.textContent = `${visiblePage} / ${totalPages}`;
  });
}, { passive: true });

// 줌 컨트롤
function applyZoom(newScale) {
  zoomScale = Math.max(0.5, Math.min(3.5, newScale));
  const targetWidth = Math.round(basePageWidthPx * zoomScale);
  for (const card of elPages.children) {
    card.style.width = `${targetWidth}px`;
  }
  updateZoomLabel();
}

function updateZoomLabel() {
  elZoomFit.textContent = `${Math.round(zoomScale * 100)}%`;
}

document.getElementById('btn-zoom-in').addEventListener('click', () => applyZoom(zoomScale + 0.25));
document.getElementById('btn-zoom-out').addEventListener('click', () => applyZoom(zoomScale - 0.25));
elZoomFit.addEventListener('click', () => {
  basePageWidthPx = Math.min(window.innerWidth - 16, 860);
  applyZoom(1.0);
});

// ========================
// 본문 검색 기능 (SVG 텍스트 매칭 & 하이라이트)
// ========================
function openSearchBar() {
  elSearchBar.classList.remove('hidden');
  elSearchInput.focus();
}

function closeSearchBar() {
  elSearchBar.classList.add('hidden');
  elSearchInput.value = '';
  elSearchCount.textContent = '0/0';
  clearSearchHighlights();
}

function clearSearchHighlights() {
  document.querySelectorAll('g.search-highlights').forEach(g => g.remove());
  searchMatches = [];
  currentMatchIdx = -1;
}

function performSearch(query) {
  clearSearchHighlights();
  const q = query.trim().toLowerCase();
  if (!q || !currentDoc) {
    elSearchCount.textContent = '0/0';
    return;
  }

  ensureAllPagesRendered();

  const SVG_NS = 'http://www.w3.org/2000/svg';

  for (let p = 0; p < elPages.children.length; p++) {
    const svg = elPages.children[p].querySelector('svg');
    if (!svg) continue;

    let hlGroup = null;
    const textEls = svg.querySelectorAll('text');

    for (const textEl of textEls) {
      const content = textEl.textContent || '';
      const lower = content.toLowerCase();
      let startPos = 0;

      while (true) {
        const idx = lower.indexOf(q, startPos);
        if (idx === -1) break;
        startPos = idx + q.length;

        let box = null;
        try {
          // 정확한 부분 문자열 위치 계산 시도
          const startPt = textEl.getStartPositionOfChar(idx);
          const endPt = textEl.getEndPositionOfChar(idx + q.length - 1);
          const bbox = textEl.getBBox();
          const x = Math.min(startPt.x, endPt.x);
          const width = Math.max(Math.abs(endPt.x - startPt.x), 8);
          box = { x, y: bbox.y, width, height: bbox.height };
        } catch (_) {
          try {
            box = textEl.getBBox();
          } catch (__) {
            box = null;
          }
        }

        if (box && box.width > 0 && box.height > 0) {
          if (!hlGroup) {
            hlGroup = document.createElementNS(SVG_NS, 'g');
            hlGroup.setAttribute('class', 'search-highlights');
            svg.appendChild(hlGroup);
          }
          const rect = document.createElementNS(SVG_NS, 'rect');
          rect.setAttribute('x', String(box.x - 1));
          rect.setAttribute('y', String(box.y - 1));
          rect.setAttribute('width', String(box.width + 2));
          rect.setAttribute('height', String(box.height + 2));
          rect.setAttribute('rx', '2');
          rect.setAttribute('fill', 'rgba(250, 204, 21, 0.45)');
          rect.setAttribute('stroke', 'rgba(234, 179, 8, 0.85)');
          rect.setAttribute('stroke-width', '0.8');
          hlGroup.appendChild(rect);

          searchMatches.push({ pageIndex: p, rectEl: rect });
        }
      }
    }
  }

  if (searchMatches.length > 0) {
    jumpToMatch(0);
  } else {
    elSearchCount.textContent = '0/0';
    showStatus('일치하는 내용이 없습니다.', 1800);
  }
}

function jumpToMatch(index) {
  if (!searchMatches.length) return;
  // 이전 활성 하이라이트 복원
  if (currentMatchIdx >= 0 && searchMatches[currentMatchIdx]) {
    searchMatches[currentMatchIdx].rectEl.setAttribute('fill', 'rgba(250, 204, 21, 0.45)');
  }

  currentMatchIdx = (index + searchMatches.length) % searchMatches.length;
  const active = searchMatches[currentMatchIdx];
  active.rectEl.setAttribute('fill', 'rgba(249, 115, 22, 0.65)');
  elSearchCount.textContent = `${currentMatchIdx + 1}/${searchMatches.length}`;
  active.rectEl.scrollIntoView({ behavior: 'smooth', block: 'center', inline: 'center' });
}

btnSearchToggle.addEventListener('click', () => {
  if (elSearchBar.classList.contains('hidden')) openSearchBar();
  else closeSearchBar();
});

let searchDebounce = null;
elSearchInput.addEventListener('input', () => {
  clearTimeout(searchDebounce);
  searchDebounce = setTimeout(() => performSearch(elSearchInput.value), 250);
});
elSearchInput.addEventListener('keydown', (e) => {
  if (e.key === 'Enter') {
    e.preventDefault();
    if (searchMatches.length > 0) jumpToMatch(currentMatchIdx + 1);
    else performSearch(elSearchInput.value);
  }
});
document.getElementById('btn-search-prev').addEventListener('click', () => jumpToMatch(currentMatchIdx - 1));
document.getElementById('btn-search-next').addEventListener('click', () => jumpToMatch(currentMatchIdx + 1));
document.getElementById('btn-search-close').addEventListener('click', closeSearchBar);

// ========================
// PDF 저장 / 인쇄 기능
// ========================
btnPdf.addEventListener('click', () => {
  if (!currentDoc) return;
  showStatus('PDF 준비 중...');
  requestAnimationFrame(() => {
    ensureAllPagesRendered();
    clearSearchHighlights();
    hideStatus();

    const pdfJobName = currentFileName.replace(/\.(hwp|hwpx)$/i, '') || 'document';
    if (window.AndroidBridge && typeof window.AndroidBridge.exportPdf === 'function') {
      window.AndroidBridge.exportPdf(pdfJobName);
    } else {
      window.print();
    }
  });
});

// ========================
// 파일 열기 & 폰트 모달
// ========================
function requestOpenFile() {
  if (window.AndroidBridge && typeof window.AndroidBridge.openFilePicker === 'function') {
    window.AndroidBridge.openFilePicker();
  } else {
    elFallbackFileInput.click();
  }
}

btnOpen.addEventListener('click', requestOpenFile);
btnOpenHero.addEventListener('click', requestOpenFile);

elFallbackFileInput.addEventListener('change', async (e) => {
  const file = e.target.files?.[0];
  if (!file) return;
  const bytes = new Uint8Array(await file.arrayBuffer());
  await openDocumentBytes(bytes, file.name);
  e.target.value = '';
});

function collectDocumentFonts() {
  const found = new Set();
  document.querySelectorAll('#pages svg text').forEach(el => {
    const raw = el.getAttribute('font-family') || el.style.fontFamily || '';
    const primary = raw.split(',')[0]?.replace(/^['"]+|['"]+$/g, '').trim();
    if (primary) found.add(primary);
  });
  return Array.from(found).sort();
}

function renderFontModalContent() {
  elUserFontCount.textContent = String(userFontsCache.length);
  elUserFontList.replaceChildren();

  if (userFontsCache.length === 0) {
    const li = document.createElement('li');
    li.className = 'font-item';
    li.innerHTML = `<span class="font-item-name" style="color: var(--text-muted)">추가된 사용자 폰트가 없습니다.</span>`;
    elUserFontList.appendChild(li);
  } else {
    for (const f of userFontsCache) {
      const li = document.createElement('li');
      li.className = 'font-item';
      const span = document.createElement('span');
      span.className = 'font-item-name';
      span.textContent = f.filename;
      const delBtn = document.createElement('button');
      delBtn.className = 'font-del-btn';
      delBtn.textContent = '삭제';
      delBtn.addEventListener('click', () => {
        if (window.AndroidBridge?.deleteUserFont) {
          window.AndroidBridge.deleteUserFont(f.filename);
        }
      });
      li.append(span, delBtn);
      elUserFontList.appendChild(li);
    }
  }

  if (currentDoc) {
    ensureAllPagesRendered();
    const docFonts = collectDocumentFonts();
    elDocFontSection.classList.remove('hidden');
    elDocFontList.replaceChildren();
    for (const fam of docFonts) {
      const norm = normalizeFamily(fam);
      let badgeClass = 'system';
      let badgeLabel = '시스템 기본';
      if (userLoadedFontFamilies.has(norm)) {
        badgeClass = 'user';
        badgeLabel = '원본 폰트';
      } else if (bundledFontFamilies.has(norm)) {
        badgeClass = 'bundled';
        badgeLabel = '내장 호환';
      }
      const li = document.createElement('li');
      li.className = 'font-item';
      li.innerHTML = `<span class="font-item-name"></span><span class="font-badge ${badgeClass}">${badgeLabel}</span>`;
      li.querySelector('.font-item-name').textContent = fam;
      elDocFontList.appendChild(li);
    }
  } else {
    elDocFontSection.classList.add('hidden');
  }
}

btnFonts.addEventListener('click', () => {
  renderFontModalContent();
  elFontModal.classList.remove('hidden');
});

document.getElementById('btn-font-close').addEventListener('click', () => {
  elFontModal.classList.add('hidden');
});

elFontModal.addEventListener('click', (e) => {
  if (e.target === elFontModal) elFontModal.classList.add('hidden');
});

document.getElementById('btn-add-fonts').addEventListener('click', () => {
  if (window.AndroidBridge && typeof window.AndroidBridge.openFontPicker === 'function') {
    window.AndroidBridge.openFontPicker();
  } else {
    showStatus('안드로이드 앱에서 폰트 추가가 가능합니다.', 2500);
  }
});

// ========================
// Android 네이티브 → JS 콜백
// ========================
window.onNativeDocumentReady = async (fileName, docUrl) => {
  try {
    showStatus('문서 읽는 중...');
    const res = await fetch(docUrl, { cache: 'no-store' });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const bytes = new Uint8Array(await res.arrayBuffer());
    await openDocumentBytes(bytes, fileName);
  } catch (err) {
    console.error(err);
    showStatus(`파일을 읽지 못했습니다: ${String(err)}`, 4000);
  }
};

window.onNativeFontsUpdated = async () => {
  showStatus('폰트 다시 불러오는 중...');
  userFontsCache = await loadAllFonts();
  renderFontModalContent();
  if (currentBytes) {
    await openDocumentBytes(currentBytes, currentFileName);
    showStatus('새 폰트로 문서를 다시 렌더링했습니다.', 2200);
  } else {
    hideStatus();
  }
};

bootstrap();
