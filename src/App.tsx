import { memo, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import Hls from 'hls.js';
import mpegts from 'mpegts.js';
import { isXtreamLike, SOURCE_LABELS, type ContentItem, type EpgProgram, type Source } from './types';
import { fetchM3U, parseM3U } from './lib/m3u';
import { loadSeriesEpisodes, loadVodInfo, loadXtream, normalizeServer, validateXtream } from './lib/xtream';
import { fetchEpg, nowNext } from './lib/epg';
import { dedupeItems, normalizeName } from './lib/dedupe';
import { loadState, saveState, toggleFavorite, upsertHistory, defaultImage, type AppState, type ImageSettings, type AudioSettings } from './lib/store';
import { fetchText, withScheme } from './lib/http';
import { cacheGet, cachePut, cacheClear, cacheGetRaw, cachePutRaw } from './lib/cache';
import { searchSubtitle, cleanTitle } from './lib/subsearch';

type Tab = 'home' | 'live' | 'epg' | 'movies' | 'series' | 'animes' | 'favorites' | 'account' | 'settings' | 'search' | 'themes' | 'history';
const uid = () => Math.random().toString(36).slice(2, 10);
const fmtTime = (t: number) => new Date(t).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
const fmtClock = (s: number) => {
  if (!isFinite(s) || s < 0) return '0:00';
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), sec = Math.floor(s % 60);
  return h ? `${h}:${String(m).padStart(2, '0')}:${String(sec).padStart(2, '0')}` : `${m}:${String(sec).padStart(2, '0')}`;
};

const NAV_ICONS: Record<string, ReactNode> = {
  home: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M3 10.5 12 3l9 7.5"/><path d="M5 9.5V21h14V9.5"/><path d="M9.5 21v-6h5v6"/></svg>,
  movies: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 4v16M17 4v16M3 9h4M3 15h4M17 9h4M17 15h4"/></svg>,
  series: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><rect x="3" y="7" width="18" height="13" rx="2"/><path d="m8 3 4 4 4-4"/></svg>,
  animes: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 3l1.9 5.6L19.5 10l-5.6 1.9L12 17.5l-1.9-5.6L4.5 10l5.6-1.4z"/><path d="M19 15.5l.8 2.2 2.2.8-2.2.8L19 21.5l-.8-2.2-2.2-.8 2.2-.8z"/></svg>,
  epg: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><rect x="3" y="5" width="18" height="13" rx="2"/><path d="M7 9.5h6M7 13h10M8 21h8"/></svg>,
  live: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><circle cx="12" cy="12" r="2.2" fill="currentColor" stroke="none"/><path d="M7.5 7.5a6.4 6.4 0 0 0 0 9M16.5 7.5a6.4 6.4 0 0 1 0 9M4.8 4.8a10.2 10.2 0 0 0 0 14.4M19.2 4.8a10.2 10.2 0 0 1 0 14.4"/></svg>,
  favorites: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 20.5S4 15.5 4 9.8A4.6 4.6 0 0 1 12 7a4.6 4.6 0 0 1 8 2.8c0 5.7-8 10.7-8 10.7z"/></svg>,
  account: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><circle cx="12" cy="8" r="4"/><path d="M4.5 20.5c1.4-3.4 4.2-5 7.5-5s6.1 1.6 7.5 5"/></svg>,
  settings: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><circle cx="12" cy="12" r="3.2"/><path d="M12 2.8v3M12 18.2v3M2.8 12h3M18.2 12h3M5.5 5.5l2.1 2.1M16.4 16.4l2.1 2.1M18.5 5.5l-2.1 2.1M7.6 16.4l-2.1 2.1"/></svg>,
};
const NAV_ITEMS: [Tab, string][] = [
  ['home', 'Início'], ['live', 'TV ao vivo'], ['epg', 'Guia (EPG)'], ['movies', 'Filmes'],
  ['series', 'Séries'], ['animes', 'Animes'], ['favorites', 'Favoritos'],
  ['account', 'Minha conta'], ['settings', 'Configurações'],
];

export default function App() {
  useEffect(() => {
    const ua = navigator.userAgent;
    const isTv = /TV|AFT|BRAVIA|MiTV|SHIELD|Chromecast/i.test(ua)
      || (window.screen.width >= 1280 && navigator.maxTouchPoints === 0);
    if (isTv) document.documentElement.classList.add('perf-lite');
  }, []);
  const [state, setState] = useState<AppState>(() => loadState());
  const [tab, setTab] = useState<Tab>('home');
  const [rawItems, setItems] = useState<ContentItem[]>([]);
  // Todas as listas/contas juntas, sem conteúdo repetido.
  const items = useMemo(
    () => dedupeItems(rawItems, state.favorites),
    [rawItems, state.favorites]);
  const [epg, setEpg] = useState<Map<string, EpgProgram[]>>(new Map());
  const [query, setQuery] = useState('');
  const [debouncedQuery, setDebouncedQuery] = useState('');
  useEffect(() => {
    const t = setTimeout(() => setDebouncedQuery(query), 220);
    return () => clearTimeout(t);
  }, [query]);
  const [category, setCategory] = useState('Todas');
  const [catAll, setCatAll] = useState(false);
  useEffect(() => { setCatAll(false); }, [tab]);
  const [selected, setSelected] = useState<ContentItem | null>(null);
  const [playing, setPlaying] = useState<ContentItem | null>(null);
  const [webFallback, setWebFallback] = useState(false);
  const [toast, setToast] = useState('');
  const [loading, setLoading] = useState('');
  type StageState = 'waiting' | 'done';
  const [stages, setStages] = useState<Record<'live' | 'vod' | 'series' | 'guide', StageState> | null>(null);
  const [sortAz, setSortAz] = useState(false);
  const [entered, setEntered] = useState(() => loadState().sources.length > 0);
  // Abertura animada: cobre a tela desde o primeiro quadro ate o conteudo
  // terminar de carregar (minimo pra animacao respirar), depois sai suave.
  const [boot, setBoot] = useState<'on' | 'leaving' | 'off'>('on');
  const [initialDone, setInitialDone] = useState(false);
  const updateChecked = useRef(false);
  async function checkUpdate(manual: boolean) {
    const plugin = beeUpdate();
    if (!plugin?.getVersion) {
      if (manual) setToast('Atualização pelo app funciona no APK instalado (celular/TV).');
      return;
    }
    try {
      if (manual) setToast('Procurando versão nova…');
      const mine = await plugin.getVersion();
      const r = await fetchText(UPDATE_JSON_URL, 15000);
      if (!r.ok) throw new Error('sem resposta');
      const info = JSON.parse(r.text);
      if (Number(info.versionCode) > Number(mine.versionCode) && info.apkUrl) {
        if (!manual) {
          setToast(`Nova versão ${info.versionName ?? ''} disponível! Vai em Configurações → Atualizar app.`);
          return;
        }
        setToast(`Nova versão ${info.versionName ?? ''} disponível! Baixando… ${info.notes ?? ''}`.trim());
        const handle = await plugin.addListener('progress', (ev: any) => {
          if (ev.type === 'progress') setToast(`Baixando atualização… ${ev.percent}%`);
          if (ev.type === 'error') setToast(`Não consegui baixar a atualização: ${ev.message}`);
        }).catch(() => null);
        await plugin.downloadAndInstall({ url: info.apkUrl });
        handle?.remove?.();
        setToast('Download pronto: confirma a instalação na tela do Android. Conta e ajustes ficam.');
      } else if (manual) {
        setToast(`Tu já tá na versão mais nova (v${mine.versionName}).`);
      }
    } catch {
      if (manual) setToast('Não consegui verificar agora. Confere a internet da TV e tenta de novo.');
    }
  }
  useEffect(() => {
    const onCheck = () => void checkUpdate(true);
    window.addEventListener('bee-check-update', onCheck);
    return () => window.removeEventListener('bee-check-update', onCheck);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);
  const [lan, setLan] = useState<{ url: string; pin: string } | null>(null);
  const [lanMsg, setLanMsg] = useState('');
  useEffect(() => {
    let handle: any = null;
    const onLan = async () => {
      const plugin = beeLan();
      if (!plugin?.start) { setToast('Atualizar pelo Wi-Fi funciona no APK instalado (TV box/celular).'); return; }
      try {
        const info = await plugin.start();
        setLan({ url: info.url, pin: info.pin });
        setLanMsg('Esperando o arquivo… (mesmo Wi-Fi da TV)');
        handle = await plugin.addListener('lan', (ev: any) => {
          if (ev.type === 'progress') setLanMsg(`Recebendo atualização… ${ev.percent}%`);
          if (ev.type === 'uploaded') setLanMsg('Arquivo recebido! Confirma a instalação na tela.');
          if (ev.type === 'error') setLanMsg(`Erro: ${ev.message}`);
        }).catch(() => null);
      } catch {
        setToast('Não consegui abrir o servidor Wi-Fi neste aparelho.');
      }
    };
    window.addEventListener('bee-lan-update', onLan);
    return () => { window.removeEventListener('bee-lan-update', onLan); handle?.remove?.(); };
  }, []);
  function closeLan() {
    setLan(null); setLanMsg('');
    void beeLan()?.stop?.().catch(() => {});
  }
  useEffect(() => {
    if (!initialDone || updateChecked.current) return;
    updateChecked.current = true;
    const t = window.setTimeout(() => void checkUpdate(false), 4000);
    return () => window.clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [initialDone]);
  const bootStart = useRef(Date.now());
  useEffect(() => {
    if (!initialDone) return;
    const wait = Math.max(0, 700 - (Date.now() - bootStart.current));
    const t1 = window.setTimeout(() => setBoot('leaving'), wait);
    const t2 = window.setTimeout(() => setBoot('off'), wait + 60);
    return () => { window.clearTimeout(t1); window.clearTimeout(t2); };
  }, [initialDone]);

  useEffect(() => { const t = setTimeout(() => saveState(state), 700); return () => clearTimeout(t); }, [state]);
  useEffect(() => { document.documentElement.dataset.theme = state.settings.theme || 'bumblebee'; },
    [state.settings.theme]);
  useEffect(() => { if (toast) { const t = setTimeout(() => setToast(''), 4500); return () => clearTimeout(t); } }, [toast]);
  useEffect(() => { setCategory('Todas'); }, [tab]);
  useEffect(() => {
    function onKey(e: KeyboardEvent) {
      if (!['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.key)) return;
      const target = e.target as HTMLElement;
      if (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.tagName === 'SELECT') {
        if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') return; // cursor no campo
      }
      // Com modal/player aberto, o controle navega SO dentro dele (nao atras).
      const layers = [...document.querySelectorAll<HTMLElement>('.exit-confirm-overlay, .player, .lan-overlay, .overlay')];
      const scope: ParentNode = layers.length ? layers[layers.length - 1] : document;
      const els = [...scope.querySelectorAll<HTMLElement>(
        'button:not([disabled]):not(.card-play):not(.card-fav), input, select, [tabindex="0"]')];
      if (!els.length) return;
      const current = document.activeElement as HTMLElement;
      if (!els.includes(current)) {
        const preferred = scope.querySelector<HTMLElement>(
          '.exit-no, .modal-play:not([disabled]), .player-bar button, .btn-primary:not([disabled])');
        (preferred ?? els[0]).focus({ preventScroll: true }); e.preventDefault(); return;
      }
      const r = current.getBoundingClientRect();
      const cx = r.left + r.width / 2, cy = r.top + r.height / 2;
      let best: HTMLElement | null = null; let bestScore = Infinity;
      for (const el of els) {
        if (el === current) continue;
        const b = el.getBoundingClientRect();
        if (!b.width || !b.height || b.bottom < -80 || b.top > window.innerHeight + 80 || b.right < -80 || b.left > window.innerWidth + 80) continue;
        const dx = (b.left + b.width / 2) - cx, dy = (b.top + b.height / 2) - cy;
        const primary = e.key === 'ArrowRight' ? dx : e.key === 'ArrowLeft' ? -dx
          : e.key === 'ArrowDown' ? dy : -dy;
        if (primary <= 4) continue;
        const secondary = (e.key === 'ArrowLeft' || e.key === 'ArrowRight') ? Math.abs(dy) : Math.abs(dx);
        const score = primary + secondary * 2.2;
        if (score < bestScore) { bestScore = score; best = el; }
      }
      if (best) {
        best.focus({ preventScroll: true });
        // Na home nada rola: a tela e travada, foco nao empurra a pagina.
        if (!best.closest('.home-screen')) {
          best.scrollIntoView({ block: 'nearest', inline: 'nearest' });
        }
        e.preventDefault();
      }
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  // Abertura: mostra o catalogo salvo no aparelho na hora e atualiza
  // por tras. Sem cache (primeira vez), espera a rede como antes.
  const [cacheAt, setCacheAt] = useState(0);
  useEffect(() => {
    (async () => {
      const FRESH_MS = 6 * 60 * 60 * 1000;
      let fromCache = 0;
      const stale: Source[] = [];
      for (const src of state.sources) {
        const cached = await cacheGet(src.id);
        const epgCached = await cacheGetRaw<{ entries: [string, EpgProgram[]][]; savedAt: number }>(`epg:${src.id}`);
        if (epgCached?.entries?.length) {
          const nowMs = Date.now();
          const valid = epgCached.entries
            .map(([k, ps]) => [k, ps.filter((pr) => pr.stop > nowMs)] as [string, EpgProgram[]])
            .filter(([, ps]) => ps.length);
          if (valid.length) setEpg((prev) => new Map([...prev, ...valid]));
        }
        if (cached?.items.length) {
          fromCache += cached.items.length;
          setCacheAt(cached.savedAt);
          setItems((prev) => [...prev.filter((i) => i.sourceId !== src.id), ...cached.items]);
          // Cache fresco: nao baixa os 34k itens de novo competindo com a
          // navegacao. So busca o guia se ele ainda nao estiver salvo.
          if (Date.now() - cached.savedAt < FRESH_MS) {
            if (!epgCached?.entries?.length) scheduleEpg(src, 6000);
            continue;
          }
        }
        stale.push(src);
      }
      if (fromCache > 0) setInitialDone(true);
      for (const src of stale) {
        try { await loadSource(src, false, fromCache > 0); } catch { /* fonte offline não bloqueia o app */ }
      }
      setInitialDone(true);
    })();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  function scheduleEpg(src: Source, delayMs: number) {
    const epgUrl = src.epgUrl || (isXtreamLike(src.type) && src.url && src.username && src.password
      ? `${normalizeServer(src.url)}/xmltv.php?username=${encodeURIComponent(src.username)}&password=${encodeURIComponent(src.password)}`
      : '');
    if (!epgUrl) return;
    window.setTimeout(() => {
      fetchEpg(epgUrl).then((guide) => {
        if (!guide) return;
        setEpg((prev) => new Map([...prev, ...guide]));
        const nowMs = Date.now();
        const entries = [...guide.entries()]
          .map(([k, ps]) => [k, ps.filter((pr) => pr.stop > nowMs - 1800000 && pr.start < nowMs + 36 * 3600000)] as [string, EpgProgram[]])
          .filter(([, ps]) => ps.length);
        void cachePutRaw(`epg:${src.id}`, { entries, savedAt: nowMs });
      }).catch(() => undefined);
    }, delayMs);
  }

  async function loadSource(src: Source, announce = true, silent = false) {
    if (!silent) {
      setLoading(`Carregando ${src.name}…`);
      setStages({ live: 'waiting', vod: 'waiting', series: 'waiting', guide: 'waiting' });
    }
    try {
      let loaded: ContentItem[] = [];
      if (src.type === 'm3u-url' && src.url) loaded = await fetchM3U(src.url, src.id);
      else if (isXtreamLike(src.type) && src.url && src.username && src.password) {
        loaded = await loadXtream({ server: src.url, username: src.username, password: src.password }, src.id, undefined,
          (stage) => { if (!silent) setStages((st) => st ? { ...st, [stage]: 'done' } : st); });
      }
      if (loaded.length) {
        for (const it of loaded) if (!it.norm) it.norm = normalizeName(it.name);
        void cachePut(src.id, loaded);
        setCacheAt(Date.now());
        setItems((prev) => [...prev.filter((i) => i.sourceId !== src.id), ...loaded]);
        if (announce) setToast(`${src.name}: ${loaded.length} itens carregados.`);
      }
      if (!silent && (src.type === 'm3u-url' || src.type === 'm3u-file')) {
        setStages({ live: 'done', vod: 'done', series: 'done', guide: 'waiting' });
      }
      scheduleEpg(src, 4000);
      if (!silent) setStages((st) => st ? { ...st, guide: 'done' } : st);
      return loaded.length;
    } finally {
      if (!silent) {
        setLoading('');
        window.setTimeout(() => setStages(null), 700);
      }
    }
  }

  const lists = useMemo(() => {
    const live: ContentItem[] = []; const movie: ContentItem[] = [];
    const series: ContentItem[] = []; const animes: ContentItem[] = [];
    const favSet = new Set(state.favorites);
    const favorites: ContentItem[] = [];
    for (const i of items) {
      if (i.kind === 'live') live.push(i);
      else if (i.kind === 'movie') movie.push(i);
      else series.push(i);
      if (i.kind !== 'live' && /anime|animaç|desenho/i.test(`${i.category} ${i.name}`)) animes.push(i);
      if (favSet.has(i.id)) favorites.push(i);
    }
    return { live, movie, series, animes, favorites, vod: [...movie, ...series] };
  }, [items, state.favorites]);
  const continueWatching = useMemo(() => {
    const byId = new Map(items.map((i) => [i.id, i]));
    return state.history.map((h) => byId.get(h.itemId)).filter(Boolean) as ContentItem[];
  }, [items, state.history]);
  const byKind = (kind: ContentItem['kind']): ContentItem[] =>
    kind === 'live' ? lists.live : kind === 'movie' ? lists.movie : kind === 'series' ? lists.series : [];
  const { favorites, animes, vod } = lists;
  const [visible, setVisible] = useState(36);
  useEffect(() => { setVisible(36); }, [tab, category, debouncedQuery]);

  const tabBase: ContentItem[] = tab === 'live' || tab === 'epg' ? byKind('live') : tab === 'movies' ? byKind('movie')
    : tab === 'series' ? byKind('series') : tab === 'animes' ? animes
    : tab === 'favorites' ? favorites : tab === 'history' ? continueWatching : items;

  const tabItems = useMemo(() => {
    let list = tabBase;
    if (category === '__fav') { const fs = new Set(state.favorites); list = list.filter((i) => fs.has(i.id)); }
    else if (category === '__continue') {
      const ids = new Set(state.history.map((h) => h.itemId));
      list = list.filter((i) => ids.has(i.id));
    } else if (category === '__new') {
      list = [...list].sort((a, b) => (Number(b.year) || 0) - (Number(a.year) || 0));
    } else if (category !== 'Todas') list = list.filter((i) => i.category === category);
    if (debouncedQuery.trim()) { const q = debouncedQuery.toLowerCase(); list = list.filter((i) => i.name.toLowerCase().includes(q)); }
    if (sortAz) list = [...list].sort((a, b) => a.name.localeCompare(b.name, 'pt-BR'));
    return list;
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [items, tab, category, debouncedQuery, state.favorites, sortAz]);

  const categories = useMemo(() => {
    const counts = new Map<string, number>();
    for (const i of tabBase) counts.set(i.category, (counts.get(i.category) ?? 0) + 1);
    const favSet2 = new Set(state.favorites); const favCount = tabBase.filter((i) => favSet2.has(i.id)).length;
    const histIds = new Set(state.history.map((h) => h.itemId));
    const continueCount = tabBase.filter((i) => histIds.has(i.id)).length;
    const special: { id: string; label: string; count: number }[] = [
      { id: 'Todas', label: 'Todas', count: tabBase.length },
      ...(favCount ? [{ id: '__fav', label: '★ Favoritos', count: favCount }] : []),
      ...(tab === 'movies' || tab === 'series' || tab === 'animes'
        ? [...(continueCount > 0 ? [{ id: '__continue', label: 'Continuar assistindo', count: continueCount }] : []),
           { id: '__new', label: 'Lançamentos', count: tabBase.length }]
        : []),
    ];
    return [...special, ...[...counts.entries()].sort((a, b) => a[0].localeCompare(b[0], 'pt-BR'))
      .map(([name, count]) => ({ id: name, label: name, count }))];
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [items, tab, state.favorites]);
  useEffect(() => { setCategory('Todas'); }, [tab]);

  const [exitConfirm, setExitConfirm] = useState(false);
  const exitConfirmRef = useRef(false);
  exitConfirmRef.current = exitConfirm;
  useEffect(() => {
    if (exitConfirm) {
      document.querySelector<HTMLElement>('.exit-no')?.focus({ preventScroll: true });
    }
  }, [exitConfirm]);
  const backRef = useRef<() => boolean>(() => false);
  backRef.current = () => {
    if (exitConfirmRef.current) { setExitConfirm(false); return true; }
    if (playing) {
      const inner = (window as any).__beePlayerBack as (() => boolean) | undefined;
      if (inner && inner()) return true;
      setPlaying(null); return true;
    }
    if (selected) { setSelected(null); return true; }
    if (tab !== 'home') {
      if (category !== 'Todas') { setCategory('Todas'); return true; }
      setQuery(''); setTab('home'); return true;
    }
    // Na home, voltar pergunta antes de sair (padrao da referencia).
    setExitConfirm(true);
    return true;
  };
  useEffect(() => {
    (window as any).__beeBack = () => backRef.current();
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape' || e.key === 'BrowserBack' || e.key === 'GoBack') {
        if (backRef.current()) e.preventDefault();
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);
  const beeCatalog = (): any => (window as any).Capacitor?.Plugins?.BeeCatalog;
  const exportedKey = useRef('');
  const exportCatalog = useCallback(async (force = false) => {
    const plugin = beeCatalog();
    if (!plugin?.writeFile || !items.length) return;
    const key = `${items.length}|${items[0]?.id}|${items[items.length - 1]?.id}`;
    if (!force && exportedKey.current === key) return;
    exportedKey.current = key;
    const payload = {
      items: items.map((i) => ({
        id: i.id, kind: i.kind, name: i.name, url: i.url, logo: i.logo ?? '',
        category: i.category, tvgId: i.tvgId ?? '', year: i.year ?? '',
        rating: i.rating ?? '', description: i.description ?? '',
        sourceId: i.sourceId, seriesId: i.seriesId ?? '',
      })),
      sources: state.sources.map((src) => ({
        id: src.id, type: src.type, url: src.url ?? '',
        username: src.username ?? '', password: src.password ?? '',
      })),
      history: state.history.map((h) => ({ itemId: h.itemId, position: h.position })),
      theme: state.settings.theme || 'bumblebee',
    };
    await plugin.writeFile({ name: 'catalog.json', content: JSON.stringify(payload) })
      .catch(() => { exportedKey.current = ''; });
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [items]);
  useEffect(() => {
    if (!items.length) return;
    const t = setTimeout(() => { void exportCatalog(); }, 2500);
    return () => clearTimeout(t);
  }, [items, exportCatalog]);
  useEffect(() => {
    const plugin = beeCatalog();
    if (!plugin?.writeFile) return;
    const t = setTimeout(() => {
      void plugin.writeFile({ name: 'favorites.json', content: JSON.stringify(state.favorites) }).catch(() => {});
      void plugin.writeFile({
        name: 'history.json',
        content: JSON.stringify(state.history.map((h) => ({ itemId: h.itemId, position: h.position }))),
      }).catch(() => {});
    }, 600);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [state.favorites, state.history]);
  useEffect(() => {
    const plugin = beeCatalog();
    if (!plugin?.writeFile || !epg.size) return;
    const t = setTimeout(() => {
      const nowMs = Date.now();
      const out: Record<string, [string, number, number][]> = {};
      for (const [k, programs] of epg) {
        const list = programs
          .filter((pr) => pr.stop > nowMs - 1800000 && pr.start < nowMs + 12 * 3600000)
          .map((pr) => [pr.title, pr.start, pr.stop] as [string, number, number]);
        if (list.length) out[k] = list;
      }
      void plugin.writeFile({ name: 'epg.json', content: JSON.stringify(out) }).catch(() => {});
    }, 1500);
    return () => clearTimeout(t);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [epg]);
  async function openNativeCatalog(tabName: Tab, label: string) {
    const plugin = beeCatalog();
    if (!plugin?.openCatalog) { setTab(tabName); return; }
    try {
      await exportCatalog();
      const accents = themeAccents(state.settings.theme);
      const ret = await plugin.openCatalog({
        tab: tabName, title: label, accent: accents.accent, accent2: accents.accent2,
      });
      if (Array.isArray(ret?.favorites)) {
        setState((st) => ({ ...st, favorites: ret.favorites }));
      }
      if (Array.isArray(ret?.plays)) {
        for (const playRec of ret.plays) {
          const found = items.find((i) => i.id === playRec.itemId);
          if (found && playRec.position > 5) onProgress(found, playRec.position, playRec.duration || 0);
        }
      }
    } catch {
      setTab(tabName);
    }
  }
  const play = useCallback((item: ContentItem) => {
    if (item.kind === 'series') { setSelected(item); return; }
    setSelected(null);
    setPlaying(item);
  }, []);
  const onFavorite = useCallback((id: string) =>
    setState((s) => toggleFavorite(s, id)), []);
  const cardHandlers = useMemo(() => ({
    favorites: state.favorites, epg,
    onSelect: setSelected, onPlay: play, onFavorite,
  }), [state.favorites, epg, play, onFavorite]);
  const cardProps = () => cardHandlers;

  const lastProgress = useRef(new Map<string, number>());
  function onProgress(item: ContentItem, position: number, duration: number) {
    if (item.kind === 'live' || position < 5) return;
    const last = lastProgress.current.get(item.id) ?? -99;
    if (Math.abs(position - last) < 10) return; // salva a cada ~10s, nao a cada frame
    lastProgress.current.set(item.id, position);
    setState((s) => upsertHistory(s, {
      itemId: item.id, name: item.name, logo: item.logo, url: item.url, kind: item.kind,
      category: item.category, sourceId: item.sourceId, position, duration, updatedAt: Date.now(),
    }));
  }

  async function connectSource(src: Source) {
    if (isXtreamLike(src.type)) {
      const info = await validateXtream({ server: src.url!, username: src.username!, password: src.password! });
      src.url = info.server; // guarda o endereço/porta que realmente respondeu
      setToast(`Conta válida (${info.status})${info.expDate ? `, vence em ${info.expDate.toLocaleDateString('pt-BR')}` : ''}.`);
    }
    const n = await loadSource(src);
    if (!n) throw new Error('Conectou, mas nenhum canal/filme foi retornado. Confira a conta ou a lista.');
    setState((st) => ({ ...st, sources: [...st.sources.filter((x) =>
      !(x.type === src.type && x.url === src.url && x.username === src.username)), src] }));
    setEntered(true);
  }

  async function connectFile(file: File, name: string) {
    const src: Source = { id: uid(), name: name || file.name.replace(/\.m3u8?$/i, ''), type: 'm3u-file', addedAt: Date.now() };
    const loaded = parseM3U(await file.text(), src.id);
    if (!loaded.length) throw new Error('Nenhum canal encontrado nesse arquivo M3U.');
    setItems((prev) => [...prev.filter((i) => i.sourceId !== src.id), ...loaded]);
    setState((st) => ({ ...st, sources: [...st.sources, src] }));
    setToast(`${src.name}: ${loaded.length} itens importados.`);
    setEntered(true);
  }

  if (!entered) {
    return (
      <>
        {toast && <div className="toast">{toast}</div>}
        {boot !== 'off' && <BootSplash leaving={boot === 'leaving'} loading={loading} stages={stages} ready={initialDone} />}
        {boot === 'off' && stages && <UpdateOverlay stages={stages} />}
        <LoginGate savedAccounts={state.sources.map((x) => ({ name: x.name, type: SOURCE_LABELS[x.type], username: x.username }))}
          onEnterSaved={() => setEntered(true)}
          connect={connectSource} connectFile={connectFile} />
      </>
    );
  }

  return (
    <div className="app">
      {tab !== 'home' && (
        <header className="app-header">
          <button className="header-back" aria-label="Voltar ao início"
            onClick={() => { setQuery(''); setTab('home'); }}>{UI_ICONS.back}</button>
          <LiveClock />
          <button className="header-logo" onClick={() => { setQuery(''); setTab('home'); }}>
            <img src="logo.jpg" alt="BUMBLEE BEE TV" />
            <span><small>BUMBLEE</small>BEE <em>TV</em></span>
          </button>
          <div className="header-search">
            <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="11" cy="11" r="7" fill="none" stroke="currentColor" strokeWidth="2.2"/><path d="M16.5 16.5 21 21" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round"/></svg>
            <input placeholder="Pesquisar…" value={query} autoFocus={tab === 'search'}
              onChange={(e) => setQuery(e.target.value)} />
            {query && <button aria-label="Limpar pesquisa" onClick={() => setQuery('')}>✕</button>}
          </div>
        </header>
      )}

      {boot !== 'off' && <BootSplash leaving={boot === 'leaving'} loading={loading} stages={stages} ready={initialDone} />}
      {boot === 'off' && stages && <UpdateOverlay stages={stages} />}
      {toast && <div className="toast">{toast}</div>}
      {lan && (
        <div className="lan-overlay" role="dialog" aria-label="Atualizar pelo Wi-Fi">
          <div className="lan-box">
            <img src="logo.jpg" alt="" className="lan-logo" />
            <h2>Atualizar pelo Wi-Fi</h2>
            <p>No celular ou PC <b>no mesmo Wi-Fi</b>, abre este endereço no navegador:</p>
            <div className="lan-url">{lan.url}</div>
            <p>Digita este PIN, escolhe o APK novo e aperta enviar:</p>
            <div className="lan-pin">{lan.pin}</div>
            <p className="lan-status">{lanMsg}</p>
            <button className="btn-ghost" onClick={closeLan}>Fechar</button>
          </div>
        </div>
      )}

      {exitConfirm && (
        <div className="exit-confirm-overlay">
          <div className="exit-confirm-box" role="alertdialog" aria-label="Confirmar saída">
            <p>Tem certeza que quer sair?</p>
            <div className="exit-confirm-actions">
              <button className="exit-no" autoFocus onClick={() => setExitConfirm(false)}>
                Não
              </button>
              <button className="exit-yes" onClick={() => {
                const plugin = (window as any).Capacitor?.Plugins?.BeePlayer;
                if (plugin?.exitApp) void plugin.exitApp();
                else window.close();
              }}>
                Sim, sair
              </button>
            </div>
          </div>
        </div>
      )}
      {tab === 'home' && (
        <section className="home-screen">
          <div className="home-top">
            <LiveClock className="header-clock home-clock" />
            <div className="home-brand">
              <img src="logo.jpg" alt="BUMBLEE BEE TV" />
              <span><small>BUMBLEE</small>BEE <em>TV</em></span>
            </div>
            <div className="home-top-icons">
              <button aria-label="Atualizar conteúdo" title={cacheAt ? `Catálogo salvo no aparelho em ${new Date(cacheAt).toLocaleString('pt-BR')}` : 'Atualizar conteúdo'}
                onClick={() => { for (const src of state.sources) void loadSource(src, false).catch(() => {}); }}>{UI_ICONS.refresh}<small>ATUALIZAR</small></button>
            </div>
          </div>
          <div className="home-circles">
            {([
              ['live', 'TV AO VIVO', NAV_ICONS.live, byKind('live').length],
              ['epg', 'GUIA', NAV_ICONS.epg, epg.size],
              ['movies', 'FILMES', NAV_ICONS.movies, byKind('movie').length],
              ['series', 'SÉRIES', NAV_ICONS.series, byKind('series').length],
            ] as [Tab, string, ReactNode, number][]).map(([t, label, icon, count]) => (
              <button key={t} className="home-circle" onClick={() => {
                if ((t === 'live' || t === 'movies' || t === 'series') && beeCatalog()?.openCatalog) {
                  void openNativeCatalog(t, label);
                } else setTab(t);
              }}>
                <span className="home-circle-icon">{icon}</span>{label}
                <small className="home-circle-count">{count > 0 ? count.toLocaleString('pt-BR') : t === 'epg' ? 'EPG' : '0'}</small>
              </button>
            ))}
          </div>
          <div className="home-bottom">
            <div className="home-corner">
              <button onClick={() => setTab('account')}>{UI_ICONS.user}<small>CONTA</small></button>
              <button onClick={() => setTab('themes')}>{UI_ICONS.palette}<small>TEMAS</small></button>
              <button onClick={() => setTab('search')}>{UI_ICONS.search}<small>BUSCAR</small></button>
            </div>
            <div className="home-corner">
              <button onClick={() => setTab('favorites')}>{UI_ICONS.star}<small>FAVORITOS</small></button>
              <button onClick={() => setTab('history')}>{UI_ICONS.history}<small>HISTÓRICO</small></button>
              <button onClick={() => setTab('settings')}>{UI_ICONS.gear}<small>CONFIG</small></button>
            </div>
          </div>
          {items.length === 0 && !loading && (
            <div className="empty home-empty">
              <h2>Nenhum conteúdo carregado</h2>
              <p>Sua conta não retornou canais, filmes ou séries. Confira em Configurações ou troque de conta.</p>
              <button className="btn-primary" onClick={() => setTab('settings')}>Ir para Configurações</button>
            </div>
          )}
        </section>
      )}

      <main key={tab} className={tab === 'home' ? 'page-anim home-main-hidden' : 'page-anim'}>
        {tab === 'home' ? null : tab === 'themes' ? (
          <div className="themes">
            <h2>TEMAS</h2>
            <p className="themes-sub">Escolhe a cor do teu app. Muda na hora e fica salvo.</p>
            <div className="themes-grid">
              {THEMES.map((t) => (
                <button key={t.id} data-theme={t.id}
                  className={state.settings.theme === t.id ? 'theme-card active' : 'theme-card'}
                  onClick={() => { setState((st) => ({ ...st, settings: { ...st.settings, theme: t.id } }));
                    setToast(`Tema ${t.name} aplicado.`); }}>
                  <span className="theme-preview">
                    <span className="theme-dot" /><span className="theme-bar wide" />
                    <span className="theme-bar" /><span className="theme-pill" />
                  </span>
                  <span className="theme-name">{t.name}</span>
                  <small>{t.desc}</small>
                  {state.settings.theme === t.id && <span className="theme-check">✓</span>}
                </button>
              ))}
            </div>
            <p className="hint">Animes continua dentro de Filmes/Séries, na categoria ANIMES da lista da esquerda.</p>
          </div>
        ) : tab === 'account' ? (
          <div className="account">
            <section className="account-head">
              <span className="account-avatar">{(state.profiles.find((p) => p.id === state.activeProfile)?.name ?? 'B')[0]}</span>
              <div>
                <h2>{state.profiles.find((p) => p.id === state.activeProfile)?.name ?? 'Meu perfil'}</h2>
                <p>{state.sources.length} conta(s) conectada(s) • {items.length.toLocaleString('pt-BR')} itens no catálogo</p>
              </div>
            </section>
            <div className="account-stats">
              <button onClick={() => setTab('favorites')}><b>{favorites.length}</b><span>Favoritos</span></button>
              <button onClick={() => setTab('home')}><b>{state.history.length}</b><span>No histórico</span></button>
              <button onClick={() => setTab('live')}><b>{byKind('live').length.toLocaleString('pt-BR')}</b><span>Canais</span></button>
              <button onClick={() => setTab('movies')}><b>{vod.length.toLocaleString('pt-BR')}</b><span>Filmes e séries</span></button>
            </div>
            <section className="account-card">
              <h3>Contas conectadas</h3>
              {state.sources.length === 0 && <p className="hint">Nenhuma conta conectada.</p>}
              {state.sources.map((src) => (
                <div key={src.id} className="source-row">
                  <span><b>{src.name}</b> — {SOURCE_LABELS[src.type]}</span>
                  <span className="account-ok">● ativa</span>
                </div>
              ))}
              <div className="hero-actions">
                <button className="btn-primary" onClick={() => setTab('settings')}>+ Juntar outra lista/conta</button>
                <button className="btn-ghost" onClick={() => setEntered(false)}>Trocar de conta</button>
              </div>
            </section>
            {continueWatching.length > 0 && <Row title="Histórico de reprodução" items={continueWatching} {...cardProps()} />}
            {favorites.length > 0 && <Row title="Minha lista" items={favorites} {...cardProps()} />}
          </div>
        ) : tab === 'settings' ? (
          <Settings state={state} setState={setState} items={rawItems} mergedCount={items.length} setItems={setItems}
            loadSource={loadSource} setToast={setToast} setLoading={setLoading}
            goTab={setTab} onLogout={() => setEntered(false)} />
        ) : tab === 'epg' ? (
          <div className="epg-guide">
            <div className="catalog-head">
              <b>Guia de programação</b>
              <span>{tabItems.length.toLocaleString('pt-BR')} canais</span>
              <button className={sortAz ? 'sort-btn active' : 'sort-btn'} onClick={() => setSortAz(!sortAz)}>A–Z</button>
            </div>
            {epg.size === 0 && <p className="hint">Sem guia (EPG) carregado nesta conta — os canais aparecem sem a programação. Se tua lista tiver URL de EPG/XMLTV, adiciona em Configurações.</p>}
            {tabItems.slice(0, visible).map((i) => {
              const { now, next } = nowNext(i.tvgId ? epg.get(i.tvgId) : undefined);
              return (
                <button key={i.id} className="epg-row" onClick={() => play(i)}>
                  {i.logo ? <img src={i.logo} alt="" loading="lazy" decoding="async" /> : <span className="epg-logo-fallback">{i.name.slice(0, 2).toUpperCase()}</span>}
                  <span className="epg-channel">{i.name}<small>{i.category}</small></span>
                  <span className="epg-now-cell">{now ? <>
                    <b>{fmtTime(now.start)}–{fmtTime(now.stop)}</b> {now.title}
                    <span className="epg-progress"><span style={{ width: `${Math.min(100, Math.max(0, ((Date.now() - now.start) / (now.stop - now.start)) * 100))}%` }} /></span>
                  </> : <span className="epg-none">Sem programação nesta conta</span>}</span>
                  <span className="epg-next-cell">{next ? <><b>{fmtTime(next.start)}</b> {next.title}</> : ''}</span>
                </button>
              );
            })}
            {tabItems.length > visible && (
              <LoadMore visible={visible} total={tabItems.length}
                onMore={() => setVisible((v) => Math.min(v + 36, tabItems.length))} />
            )}
          </div>
        ) : (
          <div className="catalog">
            {tab !== 'favorites' && tab !== 'history' && (
            <aside className="cat-list">
              {(catAll ? categories : categories.slice(0, 70)).map((c) => (
                <button key={c.id} className={category === c.id ? 'cat-item active' : 'cat-item'}
                  onClick={() => setCategory(c.id)}>
                  <span>{c.label}</span><small>({c.count.toLocaleString('pt-BR')})</small>
                </button>
              ))}
              {!catAll && categories.length > 70 && (
                <button className="cat-item cat-more" onClick={() => setCatAll(true)}>
                  <span>Mostrar todas</span><small>({categories.length})</small>
                </button>
              )}
            </aside>
            )}
            <div className="catalog-main">
              <div className="catalog-head">
                <b>{tab === 'favorites' ? 'Favoritos' : tab === 'history' ? 'Histórico'
                  : tab === 'search' ? 'Busca'
                  : categories.find((c) => c.id === category)?.label ?? category}</b>
                <span>{tabItems.length.toLocaleString('pt-BR')} itens</span>
                <button className={sortAz ? 'sort-btn active' : 'sort-btn'} onClick={() => setSortAz(!sortAz)}>A–Z</button>
              </div>
              {tabItems.length === 0
                ? <div className="empty">
                    <h2>{tab === 'favorites' ? 'Nenhum favorito ainda'
                      : tab === 'history' ? 'Nada assistido ainda'
                      : query ? `Nada encontrado para “${query}”` : 'Nada por aqui'}</h2>
                    <p>{tab === 'favorites' ? 'Toca na estrela de um canal, filme ou série e ele aparece aqui.'
                      : tab === 'history' ? 'O que tu assistir fica aqui pra continuar de onde parou.'
                      : query ? 'Confere a escrita ou tenta um nome mais curto.'
                      : 'Nenhum item encontrado. Adicione uma fonte em Configurações ou ajuste a busca.'}</p>
                  </div>
                : <div className="grid">{tabItems.slice(0, visible).map((i) => <Card key={i.id} item={i} {...cardProps()} />)}</div>}
              {tabItems.length > visible && (
                <LoadMore visible={visible} total={tabItems.length}
                  onMore={() => setVisible((v) => Math.min(v + 36, tabItems.length))} />
              )}
            </div>
          </div>
        )}
      </main>

      {selected && (
        <Detail item={selected} state={state} epg={epg} onClose={() => setSelected(null)} onPlay={play}
          onFavorite={(id) => setState((s) => toggleFavorite(s, id))} setToast={setToast} />
      )}
      {playing && !webFallback && (state.settings.playerEngine ?? 'screen') === 'screen'
        && !!(window as any).Capacitor?.Plugins?.BeePlayer?.playNative ? (
        <NativeScreenPlayer key={playing.id} item={playing} buffer={state.settings.buffer}
          startAt={state.history.find((h) => h.itemId === playing.id)?.position ?? 0}
          onClose={() => { setPlaying(null); setWebFallback(false); }}
          onProgress={onProgress}
          onFallback={() => setWebFallback(true)} />
      ) : playing && (
        <Player key={playing.id} item={playing} items={items} allItems={rawItems} buffer={state.settings.buffer} engine={webFallback ? 'web' : (state.settings.playerEngine ?? 'screen')}
          image={state.settings.image}
          onImageChange={(image) => setState((s) => ({ ...s, settings: { ...s.settings, image } }))}
          audio={state.settings.audio}
          onAudioChange={(audio) => setState((s) => ({ ...s, settings: { ...s.settings, audio } }))}
          startAt={state.history.find((h) => h.itemId === playing.id)?.position ?? 0}
          onClose={() => { setPlaying(null); setWebFallback(false); }} onProgress={onProgress}
          onSwitch={(i) => setPlaying(i)} />
      )}
      <footer>BEE TV — use somente listas e contas que você está autorizado a acessar.</footer>
    </div>
  );

}

function Row({ title, items, ...rest }: { title: string; items: ContentItem[] } & CardHandlers) {
  if (!items.length) return null;
  return (
    <section className="row">
      <h2>{title}</h2>
      <div className="row-scroll">{items.map((i) => <Card key={i.id} item={i} {...rest} />)}</div>
    </section>
  );
}

interface CardHandlers {
  favorites: string[];
  epg: Map<string, EpgProgram[]>;
  onSelect: (i: ContentItem) => void;
  onPlay: (i: ContentItem) => void;
  onFavorite: (id: string) => void;
}

const THEME_ACCENTS: Record<string, { accent: string; accent2: string }> = {
  bumblebee: { accent: '#FFC400', accent2: '#FFD23F' },
  azul: { accent: '#22B8FF', accent2: '#8FDCFF' },
  roxo: { accent: '#A855F7', accent2: '#D8B4FE' },
  verde: { accent: '#22C55E', accent2: '#86EFAC' },
  vermelho: { accent: '#EF4444', accent2: '#FCA5A5' },
  rosa: { accent: '#EC4899', accent2: '#F9A8D4' },
};
function themeAccents(themeId?: string) {
  return THEME_ACCENTS[themeId || 'bumblebee'] || THEME_ACCENTS.bumblebee;
}

const THEMES = [
  { id: 'bumblebee', name: 'Bumblebee', desc: 'Preto e amarelo, o original' },
  { id: 'azul', name: 'Azul Elétrico', desc: 'Preto e azul, igual ao app das fotos' },
  { id: 'roxo', name: 'Roxo Neon', desc: 'Preto e roxo' },
  { id: 'verde', name: 'Verde Esmeralda', desc: 'Preto e verde' },
  { id: 'vermelho', name: 'Vermelho Cinema', desc: 'Preto e vermelho' },
  { id: 'rosa', name: 'Rosa Choque', desc: 'Preto e rosa' },
];

const UI_ICONS: Record<string, ReactNode> = {
  search: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><circle cx="11" cy="11" r="7"/><path d="m20 20-3.8-3.8"/></svg>,
  refresh: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M20 12a8 8 0 1 1-2.3-5.6M20 3v4h-4"/></svg>,
  user: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><circle cx="12" cy="8" r="4"/><path d="M4 21c1.5-3.6 4.5-5.4 8-5.4s6.5 1.8 8 5.4"/></svg>,
  spark: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M12 3l1.9 5.6L19.5 10l-5.6 1.9L12 17.5l-1.9-5.6L4.5 10l5.6-1.4z"/><path d="M19 16l.8 2.2L22 19l-2.2.8L19 22l-.8-2.2L16 19l2.2-.8z"/></svg>,
  star: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="m12 3.5 2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8L3.5 9.7l5.9-.9z"/></svg>,
  grid: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><rect x="4" y="4" width="7" height="7" rx="1.5"/><rect x="13" y="4" width="7" height="7" rx="1.5"/><rect x="4" y="13" width="7" height="7" rx="1.5"/><rect x="13" y="13" width="7" height="7" rx="1.5"/></svg>,
  gear: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinejoin="round"><path d="M10.3 4.1a1.8 1.8 0 0 1 3.4 0l.4 2.2 2.1-.7a1.8 1.8 0 0 1 2.4 2.4l-.7 2.1 2.2.4a1.8 1.8 0 0 1 0 3.4l-2.2.4.7 2.1a1.8 1.8 0 0 1-2.4 2.4l-2.1-.7-.4 2.2a1.8 1.8 0 0 1-3.4 0l-.4-2.2-2.1.7a1.8 1.8 0 0 1-2.4-2.4l.7-2.1-2.2-.4a1.8 1.8 0 0 1 0-3.4l2.2-.4-.7-2.1a1.8 1.8 0 0 1 2.4-2.4l2.1.7z"/><circle cx="12" cy="12" r="3.1"/></svg>,
  expand: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/></svg>,
  play: <svg viewBox="0 0 24 24" fill="currentColor"><path d="M7 4.8v14.4L19 12z"/></svg>,
  monitor: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><rect x="3" y="4.5" width="18" height="12.5" rx="2"/><path d="M9 21h6M12 17v4"/></svg>,
  download: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 3v12m0 0 4.5-4.5M12 15 7.5 10.5M4 20h16"/></svg>,
  gauge: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><path d="M3.5 16.5a9 9 0 1 1 17 0"/><path d="m12 16.5 4.6-5.2"/><circle cx="12" cy="16.5" r="1.5" fill="currentColor" stroke="none"/><path d="M3.5 20.5h17"/></svg>,
  cloud: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M7 18h10a4 4 0 0 0 .8-8.0A6 6 0 0 0 6.2 8.6 4.5 4.5 0 0 0 7 18z"/></svg>,
  globe: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2"><circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.7 2.6 4 5.6 4 9s-1.3 6.4-4 9c-2.7-2.6-4-5.6-4-9s1.3-6.4 4-9z"/></svg>,
  trash: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v6M14 11v6"/></svg>,
  plus: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round"><path d="M12 5v14M5 12h14"/></svg>,
  upload: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M12 15V3m0 0L7.5 7.5M12 3l4.5 4.5M4 20h16"/></svg>,
  aspect: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><path d="M4 8V5a1 1 0 0 1 1-1h3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M8 20H5a1 1 0 0 1-1-1v-3"/><rect x="7" y="9" width="10" height="6" rx="1"/></svg>,
  cast: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><path d="M3 8V6a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6"/><path d="M3 12a9 9 0 0 1 9 9M3 16a5 5 0 0 1 5 5"/><circle cx="3.6" cy="20.4" r="1.3" fill="currentColor" stroke="none"/></svg>,
  history: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M3.5 12a8.5 8.5 0 1 1 2.5 6"/><path d="M3.5 12H8M3.5 12l1.8-4.2M12 8v4.5l3 1.8"/></svg>,
  palette: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M12 3a9 9 0 1 0 0 18c1.4 0 2-.9 2-1.8 0-.8-.6-1.3-.6-2.1 0-.9.8-1.6 1.9-1.6H17a4.5 4.5 0 0 0 4.5-4.5C21.5 6.4 17.2 3 12 3z"/><circle cx="7.5" cy="10.5" r="1.3" fill="currentColor" stroke="none"/><circle cx="12" cy="7.5" r="1.3" fill="currentColor" stroke="none"/><circle cx="16.5" cy="10.5" r="1.3" fill="currentColor" stroke="none"/></svg>,
  lock: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><rect x="5" y="10.5" width="14" height="9.5" rx="2"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/><circle cx="12" cy="15.2" r="1.6" fill="currentColor" stroke="none"/></svg>,
  eye: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="3.2"/></svg>,
  eyeOff: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M4 4l16 16M9.9 6.2A9.4 9.4 0 0 1 12 6c6 0 9.5 6 9.5 6a17.6 17.6 0 0 1-3 3.7M6 8.5A16.8 16.8 0 0 0 2.5 12S6 18 12 18c1.2 0 2.3-.2 3.3-.6"/></svg>,
  tag: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M3.5 3.5H12L20.5 12 12 20.5 3.5 12z"/><circle cx="8" cy="8" r="1.7" fill="currentColor" stroke="none"/></svg>,
  folder: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinejoin="round"><path d="M3 7a2 2 0 0 1 2-2h4l2 2.5h8A2 2 0 0 1 21 9.5V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/></svg>,
  back: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round"><path d="M15 5l-7 7 7 7"/></svg>,
  pause: <svg viewBox="0 0 24 24" fill="currentColor"><rect x="6" y="4.5" width="4" height="15" rx="1.2"/><rect x="14" y="4.5" width="4" height="15" rx="1.2"/></svg>,
  prev: <svg viewBox="0 0 24 24" fill="currentColor"><path d="M6 5h2.4v14H6zM20 5.5v13L10 12z"/></svg>,
  next: <svg viewBox="0 0 24 24" fill="currentColor"><path d="M15.6 5H18v14h-2.4zM4 5.5v13L14 12z"/></svg>,
  volume: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M4 9.5v5h3.5L12 19V5L7.5 9.5z" fill="currentColor" stroke="none"/><path d="M15.5 9.5a4 4 0 0 1 0 5M18 7a7.5 7.5 0 0 1 0 10"/></svg>,
  sliders: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round"><path d="M5 7h9M18 7h1M5 12h3M12 12h7M5 17h11M20 17h-1"/><circle cx="16" cy="7" r="2.2"/><circle cx="10" cy="12" r="2.2"/><circle cx="18" cy="17" r="2.2"/></svg>,
  logout: <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M9 21H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h3M16 17l5-5-5-5M21 12H9"/></svg>,
};

function LoadMore({ visible, total, onMore }: { visible: number; total: number; onMore: () => void }) {
  const ref = useRef<HTMLDivElement>(null);
  const moreRef = useRef(onMore);
  moreRef.current = onMore;
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const obs = new IntersectionObserver((entries) => {
      if (entries.some((e) => e.isIntersecting)) moreRef.current();
    }, { rootMargin: '700px 0px' });
    obs.observe(el);
    return () => obs.disconnect();
  }, [visible, total]);
  return (
    <div ref={ref} className="load-more-auto" aria-hidden="true">
      <span className="load-more-dot" /><span className="load-more-dot" /><span className="load-more-dot" />
      <small>{visible.toLocaleString('pt-BR')} de {total.toLocaleString('pt-BR')}</small>
    </div>
  );
}

function LiveClock({ className }: { className?: string }) {
  const [now, setNow] = useState(() => new Date());
  const lite = typeof document !== 'undefined'
    && document.documentElement.classList.contains('perf-lite');
  useEffect(() => {
    const t = setInterval(() => setNow(new Date()), lite ? 20000 : 1000);
    return () => clearInterval(t);
  }, [lite]);
  return (
    <div className={className ?? 'header-clock'}>
      <b>{now.toLocaleTimeString('pt-BR', lite
        ? { hour: '2-digit', minute: '2-digit' }
        : { hour: '2-digit', minute: '2-digit', second: '2-digit' })}</b>
      <small>{(() => { const w = now.toLocaleDateString('pt-BR', { weekday: 'long' });
        return `${w.charAt(0).toUpperCase()}${w.slice(1)} · ${now.toLocaleDateString('pt-BR', { day: '2-digit', month: 'short', year: 'numeric' })}`; })()}</small>
    </div>
  );
}

function qualityOf(name: string): string | null {
  const m = name.match(/\b(4K|UHD|FHD|FULL\s*HD|HD|SD)\b/i);
  if (!m) return null;
  const q = m[1].toUpperCase().replace(/\s+/g, ' ');
  return q === 'UHD' ? '4K' : q === 'FULL HD' ? 'FHD' : q;
}

function BootSplash({ leaving, loading, stages, ready }: {
  leaving: boolean; loading: string; ready: boolean;
  stages: Record<'live' | 'vod' | 'series' | 'guide', 'waiting' | 'done'> | null;
}) {
  const cells: [keyof NonNullable<typeof stages>, string][] = [
    ['live', 'TV AO VIVO'], ['vod', 'FILMES'], ['series', 'SÉRIES'], ['guide', 'GUIA'],
  ];
  const done = stages ? cells.filter(([k]) => stages[k] === 'done').length : 0;
  const status = ready ? 'Tudo pronto!'
    : stages
      ? done >= 4 ? 'Tudo pronto!' : `Carregando ${cells.find(([k]) => stages[k] !== 'done')?.[1].toLowerCase()}…`
      : loading || 'Preparando tua TV…';
  return (
    <div className={leaving ? 'boot-splash leaving' : 'boot-splash'} aria-label="BUMBLEE BEE TV carregando">
      <div className="boot-rays" />
      <div className="boot-center">
        <div className="boot-logo-wrap">
          <span className="boot-ring" /><span className="boot-ring r2" />
          <img src="logo.jpg" alt="BUMBLEE BEE TV" className="boot-logo" />
        </div>
        <div className="boot-title"><small>BUMBLEE</small>BEE <em>TV</em></div>
        <div className="boot-bar"><span style={{ width: ready ? '100%' : stages ? `${Math.max(12, (done / 4) * 100)}%` : '38%' }}
          className={ready || stages ? '' : 'boot-bar-anim'} /></div>
        <p className="boot-status">{status}</p>
        {stages && (
          <div className="boot-cells">
            {cells.map(([k, label]) => (
              <span key={k} className={stages[k] === 'done' ? 'boot-cell done' : 'boot-cell'}>
                {stages[k] === 'done' ? '✓ ' : ''}{label}
              </span>
            ))}
          </div>
        )}
      </div>
    </div>
  );
}

function UpdateOverlay({ stages }: { stages: Record<'live' | 'vod' | 'series' | 'guide', 'waiting' | 'done'> }) {
  const cells: [keyof typeof stages, string][] = [
    ['live', 'TV AO VIVO'], ['vod', 'FILMES'], ['series', 'SÉRIES'], ['guide', 'GUIA'],
  ];
  const done = cells.filter(([k]) => stages[k] === 'done').length;
  return (
    <div className="update-overlay">
      <div className="update-box">
        <h2>Atualizando conteúdo</h2>
        <div className="update-cells">
          {cells.map(([k, label]) => (
            <div key={k} className={stages[k] === 'done' ? 'update-cell done' : 'update-cell'}>
              <b>{label}</b>
              <span>{stages[k] === 'done' ? 'Concluído!' : 'Aguardando…'}</span>
            </div>
          ))}
        </div>
        <div className="spinner" />
        <p>Por favor, aguarde…</p>
        <div className="update-bar"><span style={{ width: `${(done / 4) * 100}%` }} /></div>
      </div>
    </div>
  );
}

const Card = memo(function Card({ item, favorites, epg, onSelect, onPlay, onFavorite }: { item: ContentItem } & CardHandlers) {
  const { now } = item.kind === 'live' ? nowNext(item.tvgId ? epg.get(item.tvgId) : undefined) : { now: undefined };
  const fav = favorites.includes(item.id);
  const q = qualityOf(item.name);
  const thumb = item.logo && item.kind !== 'live'
    ? item.logo.replace(/(image\.tmdb\.org\/t\/p\/)(?:w\d+|original)\//, '$1w185/')
    : item.logo;
  return (
    <article className={`card kind-${item.kind}`} tabIndex={0} onClick={() => onSelect(item)}
      onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); onSelect(item); } }}>
      <div className="card-art">
        {thumb
          ? <img src={thumb} alt="" loading="lazy" decoding="async" onError={(e) => { (e.target as HTMLImageElement).style.display = 'none'; }} />
          : <span className="card-initial">{item.name.slice(0, 2).toUpperCase()}</span>}
        {q && <span className={`quality-badge q-${q.toLowerCase()}`}>{q}</span>}
        {item.kind === 'live' && !q && <span className="live-badge">AO VIVO</span>}
        <button className="card-play" onClick={(e) => { e.stopPropagation(); onPlay(item); }} aria-label="Assistir">▶</button>
        <button className={fav ? 'card-fav on' : 'card-fav'} aria-label="Favoritar"
          onClick={(e) => { e.stopPropagation(); onFavorite(item.id); }}>{fav ? '★' : '☆'}</button>
      </div>
      <h3>{item.name}</h3>
      <p>{now ? `Agora: ${now.title}` : item.category}{item.year ? ` • ${item.year}` : ''}{item.rating ? ` • ★ ${item.rating}` : ''}</p>
    </article>
  );
});

function Detail({ item, state, epg, onClose, onPlay, onFavorite, setToast }: {
  item: ContentItem; state: AppState; epg: Map<string, EpgProgram[]>;
  onClose: () => void; onPlay: (i: ContentItem) => void; onFavorite: (id: string) => void;
  setToast: (s: string) => void;
}) {
  const [episodes, setEpisodes] = useState<ContentItem[]>([]);
  const [info, setInfo] = useState(item);
  const [busy, setBusy] = useState(false);
  const fav = state.favorites.includes(item.id);
  const programs = item.tvgId ? epg.get(item.tvgId) : undefined;
  const { now, next } = nowNext(programs);

  useEffect(() => {
    const src = state.sources.find((s) => s.id === item.sourceId);
    if (!src || !isXtreamLike(src.type) || !src.url || !src.username || !src.password) return;
    const creds = { server: src.url, username: src.username, password: src.password };
    setBusy(true);
    const job = item.kind === 'series'
      ? loadSeriesEpisodes(creds, item).then(setEpisodes)
      : item.kind === 'movie'
        ? loadVodInfo(creds, item).then((v) => setInfo({ ...item, ...v, description: v.description ?? item.description }))
        : Promise.resolve();
    job.catch((e) => setToast(e.message)).finally(() => setBusy(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [item.id]);

  const seasons = useMemo(() => {
    const map = new Map<number, ContentItem[]>();
    for (const ep of episodes) map.set(ep.season ?? 1, [...(map.get(ep.season ?? 1) ?? []), ep]);
    return [...map.entries()].sort((a, b) => a[0] - b[0]);
  }, [episodes]);
  const [seasonSel, setSeasonSel] = useState<number | null>(null);
  const activeSeason = seasons.find(([n]) => n === seasonSel) ?? seasons[0];
  const firstEp = episodes[0];
  // Ao abrir os detalhes, o selecionar do controle ja cai no ASSISTIR.
  useEffect(() => {
    const t = window.setTimeout(() => {
      const active = document.activeElement as HTMLElement | null;
      if (active && active.closest('.modal')) return;
      document.querySelector<HTMLElement>('.modal-play:not([disabled])')?.focus();
    }, 80);
    return () => window.clearTimeout(t);
  }, [item.id, !!firstEp]);

  return (
    <div className="overlay" onClick={onClose}>
      <div className="modal" onClick={(e) => e.stopPropagation()}>
        <button className="modal-close" aria-label="Fechar" onClick={onClose}>✕</button>
        {info.logo
          ? <img className="modal-art" src={info.logo} alt="" />
          : <div className="modal-art modal-art-empty">{info.name.slice(0, 2).toUpperCase()}</div>}
        <div className="modal-body">
          <h2>{info.name}</h2>
          <div className="meta-chips">
            <span className="meta-chip accent">{info.category}</span>
            {info.year && <span className="meta-chip">{info.year}</span>}
            {info.rating && <span className="meta-chip">★ {info.rating}</span>}
            {info.duration && <span className="meta-chip">{info.duration}</span>}
            {qualityOf(info.name) && <span className={`meta-chip quality-badge q-${qualityOf(info.name)!.toLowerCase()}`}>{qualityOf(info.name)}</span>}
            {item.kind === 'series' && seasons.length > 0 &&
              <span className="meta-chip">{seasons.length} temporada{seasons.length > 1 ? 's' : ''} · {episodes.length} episódios</span>}
          </div>
          {now && <p className="epg-now">▶ Agora ({fmtTime(now.start)}–{fmtTime(now.stop)}): <b>{now.title}</b>{next ? <><br />A seguir ({fmtTime(next.start)}): {next.title}</> : null}</p>}
          <p className="modal-desc">{info.description ?? 'Sem sinopse disponível para este conteúdo.'}</p>
          <div className="modal-actions">
            {item.kind === 'series'
              ? <button className="btn-primary modal-play" disabled={!firstEp}
                  onClick={() => firstEp && onPlay(firstEp)}>
                  {UI_ICONS.play}<span>{busy ? 'Carregando episódios…' : firstEp
                    ? `Assistir T${firstEp.season ?? 1} · E${firstEp.episode ?? 1}` : 'Sem episódios'}</span>
                </button>
              : <button className="btn-primary modal-play" onClick={() => onPlay(info)}>
                  {UI_ICONS.play}<span>{item.kind === 'live' ? 'Assistir ao vivo' : 'Assistir'}</span>
                </button>}
            <button className={fav ? 'btn-ghost modal-fav on' : 'btn-ghost modal-fav'}
              onClick={() => onFavorite(item.id)}>
              {UI_ICONS.star}<span>{fav ? 'Nos favoritos' : 'Favoritar'}</span>
            </button>
          </div>
          {busy && item.kind !== 'series' && <p className="hint">Carregando detalhes…</p>}
          {seasons.length > 0 && activeSeason && (
            <>
              <div className="season-row">
                {seasons.map(([season, eps]) => (
                  <button key={season}
                    className={activeSeason[0] === season ? 'season-chip active' : 'season-chip'}
                    onClick={() => setSeasonSel(season)}>
                    Temporada {season}<small>{eps.length} ep.</small>
                  </button>
                ))}
              </div>
              <div className="episode-list">
                {activeSeason[1].map((ep) => (
                  <button key={ep.id} className="episode" onClick={() => onPlay(ep)}>
                    <span className="episode-num">{ep.episode ?? '–'}</span>
                    <span className="episode-name">{ep.name}</span>
                    {ep.duration && <span className="episode-dur">{ep.duration}</span>}
                    <span className="episode-play">{UI_ICONS.play}</span>
                  </button>
                ))}
              </div>
            </>
          )}
          {programs && programs.length > 0 && (
            <>
              <h3>Guia de programação</h3>
              <div className="guide">
                {programs.filter((p) => p.stop > Date.now()).slice(0, 12).map((p, i) => (
                  <div key={i} className={p === now ? 'guide-row current' : 'guide-row'}>
                    <span>{fmtTime(p.start)}–{fmtTime(p.stop)}</span><span>{p.title}</span>
                  </div>
                ))}
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}

const IMAGE_PRESETS: { id: string; label: string; values: Omit<ImageSettings, 'preset' | 'aspect'> }[] = [
  { id: 'original', label: 'Original', values: { brightness: 100, contrast: 100, saturation: 100, sharpness: 0 } },
  { id: 'vivo', label: 'Vivo', values: { brightness: 105, contrast: 112, saturation: 128, sharpness: 35 } },
  { id: 'cinema', label: 'Cinema', values: { brightness: 98, contrast: 116, saturation: 90, sharpness: 20 } },
  { id: 'nitido', label: 'Nítido', values: { brightness: 102, contrast: 108, saturation: 106, sharpness: 70 } },
  { id: 'suave', label: 'Suave', values: { brightness: 104, contrast: 95, saturation: 94, sharpness: 0 } },
];

const EQ_PRESETS: { id: string; name: string; bands: number[]; bass: number; surround: number; loudness: number }[] = [
  { id: 'normal', name: 'Normal', bands: [0, 0, 0, 0, 0], bass: 0, surround: 0, loudness: 0 },
  { id: 'cinema', name: 'Cinema', bands: [6, 3, 0, 2, 5], bass: 60, surround: 50, loudness: 25 },
  { id: 'voz', name: 'Voz clara', bands: [-4, -1, 5, 6, 2], bass: 0, surround: 0, loudness: 30 },
  { id: 'grave', name: 'Grave forte', bands: [9, 6, 1, 0, 1], bass: 90, surround: 30, loudness: 20 },
  { id: 'turbo', name: 'Volume turbinado', bands: [2, 1, 2, 2, 2], bass: 30, surround: 0, loudness: 100 },
];
const ASPECTS: { id: string; name: string; desc: string }[] = [
  { id: 'original', name: 'Original', desc: 'Proporção que veio do painel, sem cortar nem esticar' },
  { id: 'preencher', name: 'Preencher tela', desc: 'Enche a tela toda cortando as bordas (sem distorcer)' },
  { id: 'esticar', name: 'Esticar', desc: 'Força a tela toda; pode deixar as pessoas largas ou finas' },
  { id: '16:9', name: '16:9', desc: 'Formato padrão de TV e filme' },
  { id: '4:3', name: '4:3', desc: 'Formato antigo, bom pra canal velho e desenho clássico' },
  { id: '21:9', name: '21:9 Cinema', desc: 'Tela bem larga, estilo cinema' },
];
function aspectStyle(aspect: string): React.CSSProperties {
  if (aspect === 'preencher') return { objectFit: 'cover' };
  if (aspect === 'esticar') return { objectFit: 'fill' };
  const ratio = aspect === '16:9' ? 16 / 9 : aspect === '4:3' ? 4 / 3 : aspect === '21:9' ? 21 / 9 : 0;
  if (!ratio) return { objectFit: 'contain' };
  return {
    objectFit: 'fill', position: 'absolute', inset: 0, margin: 'auto',
    width: `min(100vw, calc(100vh * ${ratio}))`,
    height: `min(100vh, calc(100vw / ${ratio}))`,
  };
}
const EQ_FREQS = ['60 Hz', '230 Hz', '910 Hz', '3,6 kHz', '14 kHz'];
const beeAudio = (): any => (window as any).Capacitor?.Plugins?.BeeAudio;
const beePlayer = (): any => (window as any).Capacitor?.Plugins?.BeePlayer;
const beeUpdate = (): any => (window as any).Capacitor?.Plugins?.BeeUpdate;
const beeLan = (): any => (window as any).Capacitor?.Plugins?.BeeLan;
// Onde o app procura versao nova. Publicar: subir o APK numa Release do
// GitHub e atualizar este version.json com versionCode/apkUrl/notes.
const UPDATE_JSON_URL = 'https://raw.githubusercontent.com/fernandofsantosdev-source/bee-tv/main/version.json';

interface Cue { start: number; end: number; text: string }
function parseSubtitles(raw: string): Cue[] {
  const text = raw.replace(/\r/g, '');
  const cues: Cue[] = [];
  const toSec = (t: string) => {
    const m = t.trim().match(/(\d+):(\d{2}):(\d{2})[,.](\d{1,3})/);
    if (!m) return 0;
    return Number(m[1]) * 3600 + Number(m[2]) * 60 + Number(m[3]) + Number(m[4].padEnd(3, '0')) / 1000;
  };
  for (const block of text.split(/\n\n+/)) {
    const lines = block.split('\n').filter((l) => l.trim() && !/^\d+$/.test(l.trim()) && l.trim() !== 'WEBVTT');
    const timing = lines.find((l) => l.includes('-->'));
    if (!timing) continue;
    const [a, b] = timing.split('-->');
    const body = lines.slice(lines.indexOf(timing) + 1).join('\n')
      .replace(/<[^>]+>/g, '').replace(/\{\\[^}]+\}/g, '').trim();
    if (body) cues.push({ start: toSec(a), end: toSec(b), text: body });
  }
  return cues.sort((x, y) => x.start - y.start);
}

/**
 * Player nativo em tela propria (estilo XCIPTV): abre a Activity Android
 * do ExoPlayer em tela cheia, sem WebView por cima. Se um formato nao
 * abrir, tenta o proximo; se nenhum abrir, cai pro player reserva.
 */
function NativeScreenPlayer({ item, buffer, startAt, onClose, onProgress, onFallback }: {
  item: ContentItem; buffer: string; startAt: number;
  onClose: () => void;
  onProgress: (i: ContentItem, p: number, d: number) => void;
  onFallback: () => void;
}) {
  const [attempt, setAttempt] = useState(0);
  const launchedRef = useRef('');
  const variants = (() => {
    if (item.kind !== 'live') return [item.url];
    if (/\.(m3u8|ts)(\?|$)/i.test(item.url)) {
      return ['m3u8', 'ts', ''].map((ext) =>
        item.url.replace(/\.(m3u8|ts)(\?|$)/i, ext ? `.${ext}$2` : '$2'));
    }
    if (/\/live\//.test(item.url)) return [item.url, `${item.url}.ts`, `${item.url}.m3u8`];
    return [item.url];
  })();
  useEffect(() => {
    const key = `${item.id}|${attempt}`;
    if (launchedRef.current === key) return;
    launchedRef.current = key;
    const plugin = beePlayer();
    if (!plugin?.playNative) { onFallback(); return; }
    let alive = true;
    const accents = themeAccents(document.documentElement.dataset.theme);
    plugin.playNative({
      url: variants[Math.min(attempt, variants.length - 1)],
      title: item.name,
      poster: (item as any).logo || '',
      accent: accents.accent,
      accent2: accents.accent2,
      buffer,
      startMs: item.kind !== 'live' && startAt > 10 ? Math.round(startAt * 1000) : 0,
    }).then((ret: any) => {
      if (!alive) return;
      if (ret?.error) {
        if (attempt < variants.length - 1) setAttempt(attempt + 1);
        else onFallback();
        return;
      }
      if (item.kind !== 'live' && ret?.position > 5) {
        onProgress(item, ret.position, ret.duration || 0);
      }
      onClose();
    }).catch(() => { if (alive) onFallback(); });
    return () => { alive = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [item.id, attempt]);
  return (
    <div className="player native-screen-wait">
      <div className="player-waiting"><div className="spinner" />
        <span>{attempt > 0
          ? `Tentando outro formato (${attempt + 1}/${variants.length})…`
          : `Abrindo ${item.name}…`}</span>
      </div>
    </div>
  );
}

function Player({ item: propItem, items, allItems, buffer, engine, image, onImageChange, audio, onAudioChange, startAt, onClose, onProgress, onSwitch }: {
  item: ContentItem; items: ContentItem[]; allItems: ContentItem[]; buffer: string; engine: 'screen' | 'web' | 'native';
  image: ImageSettings; onImageChange: (i: ImageSettings) => void;
  audio: AudioSettings; onAudioChange: (a: AudioSettings) => void;
  startAt: number;
  onClose: () => void; onProgress: (i: ContentItem, p: number, d: number) => void;
  onSwitch: (i: ContentItem) => void;
}) {
  const videoRef = useRef<HTMLVideoElement>(null);
  const [forceWeb, setForceWeb] = useState(false);
  const [forceNative, setForceNative] = useState(false);
  const native = !!beePlayer()?.load && (forceNative || (engine === 'native' && !forceWeb));
  useEffect(() => {
    if (!native) return;
    document.body.classList.add('native-player');
    return () => {
      document.body.classList.remove('native-player');
      void beePlayer()?.stop?.().catch(() => {});
    };
  }, [native]);
  useEffect(() => {
    if (!native) return;
    const apply = () => void beePlayer()?.setAspect({ mode: image.aspect ?? 'original' }).catch(() => {});
    apply();
    window.addEventListener('resize', apply);
    return () => window.removeEventListener('resize', apply);
  }, [native, image.aspect]);
  const boxRef = useRef<HTMLDivElement>(null);
  const [playing, setPlaying] = useState(true);
  const [time, setTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [volume, setVolume] = useState(1);
  const [error, setError] = useState('');
  const [waiting, setWaiting] = useState(true);
  const [retry, setRetry] = useState(0);
  const [attempt, setAttempt] = useState(0);
  const [videoKey, setVideoKey] = useState(0);
  const [copyOverride, setCopyOverride] = useState<ContentItem | null>(null);
  const resumePosRef = useRef(0);
  const item = copyOverride ?? propItem;
  const failedRef = useRef(-1);
  // Painéis entregam o mesmo canal em HLS (.m3u8), TS (.ts) ou sem extensão.
  // Se um formato falhar, tenta o próximo sozinho antes de mostrar erro.
  const variants = (() => {
    if (item.kind !== 'live') return [item.url];
    if (/\.(m3u8|ts)(\?|$)/i.test(item.url)) {
      return ['m3u8', 'ts', ''].map((ext) =>
        item.url.replace(/\.(m3u8|ts)(\?|$)/i, ext ? `.${ext}$2` : '$2'));
    }
    if (/\/live\//.test(item.url)) return [item.url, `${item.url}.ts`, `${item.url}.m3u8`];
    return [item.url];
  })();
  const streamUrl = variants[Math.min(attempt, variants.length - 1)];
  const startedRef = useRef(false);
  const lastProgressRef = useRef(0);
  const triedOtherEngine = useRef(false);
  function failover() {
    // Ja estava tocando: nao troca de formato no meio (isso reinicia e trava).
    if (startedRef.current) { setWaiting(true); return; }
    if (failedRef.current === attempt) return;
    failedRef.current = attempt;
    if (attempt < variants.length - 1) { setWaiting(true); setAttempt(attempt + 1); return; }
    // Acabaram os formatos neste player: troca de player sozinho uma vez.
    if (!triedOtherEngine.current && !!beePlayer()?.load) {
      triedOtherEngine.current = true;
      failedRef.current = -1;
      setWaiting(true); setAttempt(0);
      if (native) { setForceNative(false); setForceWeb(true); }
      else { setForceWeb(false); setForceNative(true); }
      return;
    }
    setWaiting(false);
    setError(/4k|uhd|2160/i.test(item.name)
      ? 'Este canal 4K usa um formato que este aparelho não decodifica no app. Tenta a versão HD/FHD do mesmo canal na lista.'
      : 'Não consegui reproduzir em nenhum formato nem player. Pode estar fora do ar no painel — tenta outro canal/filme ou de novo em instantes.');
  }
  const hlsRef = useRef<Hls | null>(null);
  const [levels, setLevels] = useState<{ index: number; height: number; width: number; bitrate: number }[]>([]);
  const [quality, setQuality] = useState(-1); // -1 = automático
  const [currentLevel, setCurrentLevel] = useState(-1);
  const [videoSize, setVideoSize] = useState('');
  const [panel, setPanel] = useState<'quality' | 'image' | 'audio' | 'cc' | 'cast' | 'format' | null>(null);
  const [showUi, setShowUi] = useState(true);
  const uiTimer = useRef<number | undefined>(undefined);
  function pokeUi() {
    setShowUi(true);
    window.clearTimeout(uiTimer.current);
    uiTimer.current = window.setTimeout(() => setShowUi(false), 3200);
  }
  useEffect(() => { pokeUi(); return () => window.clearTimeout(uiTimer.current); }, [item.id]);
  useEffect(() => {
    (window as any).__beePlayerBack = () => {
      if (panel) { setPanel(null); return true; }
      return false;
    };
    return () => { delete (window as any).__beePlayerBack; };
  }, [panel]);
  const copies = useMemo(() => {
    if (panel !== 'quality') return [propItem];
    const key = normalizeName(propItem.name);
    if (key.length < 3) return [propItem];
    const seen = new Set<string>();
    const list = allItems.filter((i) => {
      if (i.kind !== propItem.kind || normalizeName(i.name) !== key || seen.has(i.url)) return false;
      seen.add(i.url); return true;
    });
    const rank = (i: ContentItem) => {
      const q = qualityOf(i.name);
      return q === '4K' ? 4 : q === 'FHD' ? 3 : q === 'HD' ? 2 : q === 'SD' ? 0 : 1;
    };
    return (list.length ? list : [propItem]).sort((a, b) => rank(b) - rank(a));
  }, [allItems, propItem, panel]);
  const copyLabel = (i: ContentItem) => {
    const q = qualityOf(i.name);
    if (q === '4K') return '4K · 2160p';
    if (q === 'FHD') return 'FHD · 1080p';
    if (q === 'HD') return 'HD · 720p';
    if (q === 'SD') return 'SD · 480p';
    return 'Qualidade padrão';
  };
  function switchCopy(copy: ContentItem) {
    if (copy.url === item.url) return;
    resumePosRef.current = item.kind === 'live' ? 0 : (native ? time : (videoRef.current?.currentTime ?? 0));
    failedRef.current = -1; startedRef.current = false;
    setAttempt(0); setError(''); setCopyOverride(copy);
  }
  const liveChannels = useMemo(() => items.filter((i) => i.kind === 'live'), [items]);
  const idx = liveChannels.findIndex((i) => i.id === item.id);

  useEffect(() => {
    if (native) {
      setError(''); setWaiting(true); setLevels([]); setQuality(-1); setCurrentLevel(-1); setVideoSize('');
      setSubTracks([]); setSubTrackSel(-1);
      const plugin = beePlayer();
      let handle: any = null;
      let alive = true;
      plugin.addListener('state', (ev: any) => {
        if (!alive) return;
        if (ev.type === 'error') { failover(); return; }
        if (ev.type === 'tracks') {
          setSubTracks((ev.subs ?? []).map((t: any, i: number) => ({
            id: i, label: t.label, lang: (t.lang || '').toLowerCase(),
          })));
          setSubTrackSel((ev.subs ?? []).findIndex((t: any) => t.selected));
          const vids = (ev.video ?? []).map((v: any, i: number) => ({
            index: i, height: v.height || 0, width: v.width || 0, bitrate: v.bitrate || 0,
          }));
          if (vids.length > 1) setLevels(vids);
          setCurrentLevel((ev.video ?? []).findIndex((v: any) => v.selected));
          return;
        }
        setPlaying(!!ev.playing);
        setWaiting(!!ev.waiting && !ev.playing);
        if (ev.playing) { startedRef.current = true; setError(''); }
        setTime((prev) => Math.floor(prev) === Math.floor(ev.position || 0) ? prev : (ev.position || 0));
        if (ev.duration) setDuration(ev.duration);
        if (ev.width) setVideoSize(`${ev.width}×${ev.height}`);
        if (Math.abs((ev.position || 0) - lastProgressRef.current) >= 10) {
          lastProgressRef.current = ev.position || 0;
          onProgress(item, ev.position || 0, ev.duration || 0);
        }
      }).then((h: any) => { handle = h; }).catch(() => {});
      const watchdog = window.setTimeout(() => {
        if (alive && !startedRef.current) failover();
      }, 14000);
      const resumeAt = resumePosRef.current > 5 ? resumePosRef.current : startAt;
      void plugin.load({
        url: streamUrl, buffer,
        startMs: item.kind !== 'live' && resumeAt > 10 ? Math.round(resumeAt * 1000) : 0,
      }).catch(() => failover());
      return () => { alive = false; window.clearTimeout(watchdog); handle?.remove?.(); };
    }
    const video = videoRef.current;
    if (!video) return;
    setError(''); setWaiting(true); setLevels([]); setQuality(-1); setCurrentLevel(-1); setVideoSize('');
    let hls: Hls | null = null;
    let tsPlayer: any = null;
    const isHls = /\.m3u8(\?|$)/i.test(streamUrl);
    const isTs = /\.ts(\?|$)/i.test(streamUrl) || (item.kind === 'live' && !/\.\w{2,4}(\?|$)/.test(streamUrl));
    if (isHls && !video.canPlayType('application/vnd.apple.mpegurl') && Hls.isSupported()) {
      hls = new Hls({
        maxBufferLength: buffer === 'low' ? 15 : buffer === 'high' ? 90 : 45,
        maxMaxBufferLength: 120, backBufferLength: 30,
        capLevelToPlayerSize: true, lowLatencyMode: false,
        fragLoadingMaxRetry: 6, manifestLoadingMaxRetry: 4, levelLoadingMaxRetry: 4,
      });
      hlsRef.current = hls;
      hls.on(Hls.Events.MANIFEST_PARSED, (_e, data) => {
        setLevels(data.levels.map((l, index) => ({ index, height: l.height || 0, width: l.width || 0, bitrate: l.bitrate || 0 }))
          .sort((a, b) => b.height - a.height || b.bitrate - a.bitrate));
      });
      hls.on(Hls.Events.LEVEL_SWITCHED, (_e, data) => setCurrentLevel(data.level));
      const collectSubs = () => {
        const tracks = (hls as any).subtitleTracks ?? [];
        setSubTracks(tracks.map((t: any, i: number) => ({
          id: i, label: t.name || t.lang || `Legenda ${i + 1}`, lang: (t.lang || '').toLowerCase(),
        })));
        const pt = tracks.findIndex((t: any) => /^(pt|por|pb)/i.test(t.lang || '') || /portugu/i.test(t.name || ''));
        if (pt >= 0 && (hls as any).subtitleTrack !== pt) {
          (hls as any).subtitleDisplay = true;
          (hls as any).subtitleTrack = pt;
          setSubTrackSel(pt);
        }
      };
      hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, collectSubs);
      hls.on(Hls.Events.MANIFEST_PARSED, collectSubs);
      hls.loadSource(streamUrl);
      hls.attachMedia(video);
      hls.on(Hls.Events.ERROR, (_e, data) => {
        if (!data.fatal) return;
        if (data.type === Hls.ErrorTypes.MEDIA_ERROR) hls?.recoverMediaError();
        else if (startedRef.current) hls?.startLoad(); // tocando: recupera sem reiniciar
        else failover();
      });
    } else if (isTs && mpegts.isSupported()) {
      tsPlayer = mpegts.createPlayer(
        { type: 'mpegts', isLive: item.kind === 'live', url: streamUrl },
        { enableStashBuffer: true, stashInitialSize: 512 * 1024, lazyLoad: false,
          liveBufferLatencyChasing: false, autoCleanupSourceBuffer: true,
          autoCleanupMaxBackwardDuration: 30, autoCleanupMinBackwardDuration: 15 });
      tsPlayer.attachMediaElement(video);
      tsPlayer.on(mpegts.Events.ERROR, () => failover());
      tsPlayer.load();
      tsPlayer.play()?.catch?.(() => setPlaying(false));
    } else {
      video.src = streamUrl;
    }
    const onMeta = () => {
      setDuration(video.duration || 0);
      const tt = (video as any).textTracks;
      if (tt?.length && !hlsRef.current) {
        setSubTracks([...tt].map((t: any, i: number) => ({
          id: i, label: t.label || t.language || `Legenda ${i + 1}`, lang: (t.language || '').toLowerCase(),
        })));
        const pt = [...tt].findIndex((t: any) => /^(pt|por)/i.test(t.language || ''));
        if (pt >= 0) { [...tt].forEach((t: any, i: number) => { t.mode = i === pt ? 'showing' : 'disabled'; }); setSubTrackSel(pt); }
      }
      if (video.videoWidth) setVideoSize(`${video.videoWidth}×${video.videoHeight}`);
      const resumeAt = resumePosRef.current > 5 ? resumePosRef.current : startAt;
      if (resumeAt > 10 && item.kind !== 'live' && resumeAt < (video.duration || Infinity) - 10) video.currentTime = resumeAt;
      video.play().catch(() => setPlaying(false));
    };
    video.addEventListener('loadedmetadata', onMeta);
    const watchdog = window.setTimeout(() => {
      if (!startedRef.current) failover();
    }, 12000);
    return () => { window.clearTimeout(watchdog);
      video.removeEventListener('loadedmetadata', onMeta); hls?.destroy(); hlsRef.current = null;
      try { tsPlayer?.destroy(); } catch { /* já destruído */ }
      video.removeAttribute('src'); video.load(); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [item.id, item.url, retry, attempt, videoKey, native]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
      if (e.key === ' ') { e.preventDefault(); toggle(); }
      if (e.key === 'ArrowRight' && item.kind !== 'live') seekBy(10);
      if (e.key === 'ArrowLeft' && item.kind !== 'live') seekBy(-10);
      if (e.key === 'ArrowUp' && idx >= 0) onSwitch(liveChannels[(idx + 1) % liveChannels.length]);
      if (e.key === 'ArrowDown' && idx >= 0) onSwitch(liveChannels[(idx - 1 + liveChannels.length) % liveChannels.length]);
      if (e.key.toLowerCase() === 'f') fullscreen();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  function toggle() {
    if (native) {
      if (playing) { void beePlayer().pause().catch(() => {}); setPlaying(false); }
      else { void beePlayer().play().catch(() => {}); setPlaying(true); }
      return;
    }
    const v = videoRef.current; if (!v) return;
    if (v.paused) { v.play(); setPlaying(true); } else { v.pause(); setPlaying(false); }
  }
  function seekTo(seconds: number) {
    setTime(seconds);
    if (native) void beePlayer().seekTo({ seconds }).catch(() => {});
    else if (videoRef.current) videoRef.current.currentTime = seconds;
  }
  function seekBy(delta: number) {
    seekTo(Math.max(0, (native ? time : (videoRef.current?.currentTime ?? time)) + delta));
  }
  function fullscreen() {
    if (document.fullscreenElement) document.exitFullscreen();
    else boxRef.current?.requestFullscreen?.();
  }
  const [audioMsg, setAudioMsg] = useState('');
  const [deviceVol, setDeviceVol] = useState<number | null>(null);
  const [eqStatus, setEqStatus] = useState('');
  const [subTracks, setSubTracks] = useState<{ id: number; label: string; lang: string }[]>([]);
  const [subTrackSel, setSubTrackSel] = useState(-1);
  const [cues, setCues] = useState<Cue[]>([]);
  const [cueName, setCueName] = useState('');
  const [subUrl, setSubUrl] = useState('');
  const [subMsg, setSubMsg] = useState('');
  const [subKey, setSubKey] = useState(() => localStorage.getItem('bee-subkey') ?? '');
  const [subSearching, setSubSearching] = useState(false);
  const [casting, setCasting] = useState<{ connected: boolean; playing: boolean; device: string }>(
    { connected: false, playing: false, device: '' });
  useEffect(() => {
    const plugin = (window as any).Capacitor?.Plugins?.BeeCast;
    if (!plugin?.addListener) return;
    let handle: any = null;
    plugin.addListener('cast', (ev: any) => {
      if (ev.type === 'state') setCasting({ connected: !!ev.connected, playing: !!ev.playing, device: ev.device ?? '' });
      if (ev.type === 'error') setAudioMsg(ev.message);
    }).then((h: any) => { handle = h; }).catch(() => {});
    return () => handle?.remove?.();
  }, []);
  async function autoSubtitle() {
    setSubSearching(true);
    setSubMsg(`Procurando legenda em português pra “${cleanTitle(item.name).query}”…`);
    try {
      const text = await searchSubtitle(item.name, subKey);
      if (text) await loadSubtitleText(text, 'legenda automática (português)');
      else setSubMsg('Não achei legenda em português pra esse título nos serviços gratuitos. '
        + 'Se tu tiver uma chave grátis do opensubtitles.com, cola aqui embaixo que a busca fica bem melhor — ou carrega o arquivo/link.');
    } catch {
      setSubMsg('A busca de legenda falhou agora. Tenta de novo ou carrega o arquivo/link.');
    } finally { setSubSearching(false); }
  }

  // Equalizador/efeitos nativos do aparelho: nao depende do painel.
  useEffect(() => {
    const plugin = beeAudio();
    if (!plugin?.setEq) { setEqStatus('browser'); return; }
    const t = window.setTimeout(() => {
      plugin.setEq({ bands: audio.bands, bass: audio.bass, surround: audio.surround, loudness: audio.loudness })
        .then((r: any) => setEqStatus(r?.eqSupported ? 'ok' : 'sem-eq'))
        .catch(() => setEqStatus('sem-eq'));
    }, 180);
    return () => window.clearTimeout(t);
  }, [audio.bands, audio.bass, audio.surround, audio.loudness]);

  useEffect(() => {
    if (panel !== 'audio') return;
    const plugin = beeAudio();
    if (plugin?.getVolume) {
      plugin.getVolume().then((r: any) => setDeviceVol(r?.percent ?? null)).catch(() => setDeviceVol(null));
    } else setDeviceVol(Math.round(volume * 100));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [panel]);

  function setDeviceVolume(percent: number) {
    setDeviceVol(percent);
    const plugin = beeAudio();
    if (plugin?.setVolume) void plugin.setVolume({ percent }).catch(() => {});
    else { setVolume(percent / 100); if (videoRef.current) videoRef.current.volume = percent / 100; }
  }
  function applyEqPreset(id: string) {
    const preset = EQ_PRESETS.find((x) => x.id === id);
    if (!preset) return;
    onAudioChange({ ...audio, preset: id, bands: [...preset.bands],
      bass: preset.bass, surround: preset.surround, loudness: preset.loudness });
  }
  function setBand(i: number, db: number) {
    const bands = [...audio.bands]; bands[i] = db;
    onAudioChange({ ...audio, preset: 'manual', bands });
  }

  function selectSubTrack(id: number) {
    setSubTrackSel(id);
    if (native) {
      void beePlayer().selectTrack({ kind: 'text', index: id }).catch(() => {});
      if (id >= 0) { setCues([]); setCueName(''); }
      return;
    }
    const hls = hlsRef.current as any;
    if (hls) { hls.subtitleDisplay = id >= 0; hls.subtitleTrack = id; }
    const v = videoRef.current as any;
    if (v?.textTracks?.length && !hls) {
      [...v.textTracks].forEach((t: any, i: number) => { t.mode = i === id ? 'showing' : 'disabled'; });
    }
    if (id >= 0) { setCues([]); setCueName(''); }
  }
  async function loadSubtitleText(raw: string, name: string) {
    const parsed = parseSubtitles(raw);
    if (!parsed.length) { setSubMsg('Não achei legendas nesse arquivo. Confere se é .srt ou .vtt.'); return; }
    setCues(parsed); setCueName(name); setSubTrackSel(-1);
    setSubMsg(`Legenda carregada: ${parsed.length.toLocaleString('pt-BR')} falas. Já tá aparecendo no vídeo.`);
  }
  const currentCue = cues.length
    ? cues.find((c) => time >= c.start && time <= c.end)?.text : undefined;

  function cycleTrack(kind: 'audio' | 'text') {
    if (native) {
      if (kind === 'audio') void beePlayer().cycleAudio().catch(() => {});
      return;
    }
    const v = videoRef.current as any; if (!v) return;
    if (kind === 'audio' && v.audioTracks?.length > 1) {
      const cur = [...v.audioTracks].findIndex((t: any) => t.enabled);
      [...v.audioTracks].forEach((t: any, i: number) => { t.enabled = i === (cur + 1) % v.audioTracks.length; });
    }
    if (kind === 'text' && v.textTracks?.length) {
      const cur = [...v.textTracks].findIndex((t: any) => t.mode === 'showing');
      [...v.textTracks].forEach((t: any, i: number) => { t.mode = i === cur + 1 ? 'showing' : 'disabled'; });
    }
  }

  function selectQuality(index: number) {
    setQuality(index);
    if (native) void beePlayer().selectQuality({ index }).catch(() => {});
    else if (hlsRef.current) hlsRef.current.nextLevel = index; // -1 volta ao automático
  }
  const currentHeight = levels.find((l) => l.index === currentLevel)?.height;
  const qualityLabel = levels.length > 1
    ? (quality === -1 ? `Auto${currentHeight ? ` ${currentHeight}p` : ''}`
      : `${levels.find((l) => l.index === quality)?.height ?? ''}p`)
    : qualityOf(item.name) ?? (videoSize ? `${videoSize.split('×')[1]}p` : 'Qualidade');
  const sharpenK = (image.sharpness / 100) * 0.6;
  const filterChanged = image.brightness !== 100 || image.contrast !== 100
    || image.saturation !== 100 || image.sharpness > 0;
  const videoFilter = filterChanged
    ? `brightness(${image.brightness}%) contrast(${image.contrast}%) saturate(${image.saturation}%)`
      + (image.sharpness > 0 ? ' url(#bee-sharpen)' : '')
    : undefined;
  const setImage = (patch: Partial<ImageSettings>) => onImageChange({ ...image, ...patch, preset: patch.preset ?? 'custom' });

  return (
    <div className={showUi || !playing || panel ? 'player' : 'player ui-hidden'} ref={boxRef}
      onMouseMove={pokeUi} onTouchStart={pokeUi}>
      <svg width="0" height="0" style={{ position: 'absolute' }} aria-hidden="true">
        <filter id="bee-sharpen">
          <feConvolveMatrix order="3" preserveAlpha="true"
            kernelMatrix={`0 ${-sharpenK} 0 ${-sharpenK} ${1 + 4 * sharpenK} ${-sharpenK} 0 ${-sharpenK} 0`} />
        </filter>
      </svg>
      {native ? (
        <div className="native-hole" onClick={() => { toggle(); pokeUi(); }} />
      ) : (
      <video key={videoKey} ref={videoRef} autoPlay playsInline style={{ filter: videoFilter, ...aspectStyle(image.aspect ?? 'original') }}
        onClick={() => { toggle(); pokeUi(); }}
        onTimeUpdate={(e) => {
          const t = e.currentTarget.currentTime;
          setTime((prev) => Math.floor(prev) === Math.floor(t) ? prev : t);
          if (Math.abs(t - lastProgressRef.current) >= 10) {
            lastProgressRef.current = t;
            onProgress(item, t, e.currentTarget.duration || 0);
          }
        }}
        onDurationChange={(e) => setDuration(e.currentTarget.duration || 0)}
        onWaiting={() => setWaiting(true)} onPlaying={() => { startedRef.current = true; setWaiting(false); setError(''); setPlaying(true); }}
        onPause={() => setPlaying(false)}
        onError={() => failover()} />
      )}
      {waiting && !error && (
        <div className="player-waiting"><div className="spinner" />
          <span>{attempt > 0 ? `Tentando outro formato (${attempt + 1}/${variants.length})…` : triedOtherEngine.current ? 'Tentando o outro player…' : 'Conectando…'}</span>
        </div>
      )}
      {!playing && !waiting && !error && (
        <button className="player-center-play" aria-label="Reproduzir" onClick={() => { toggle(); pokeUi(); }}>{UI_ICONS.play}</button>
      )}
      {currentCue && (
        <div className={`subtitle-overlay sub-${audio.subSize}${audio.subBg ? ' sub-bg' : ''}`}>
          {currentCue.split('\n').map((line, i) => <span key={i}>{line}</span>)}
        </div>
      )}
      {error && (
        <div className="player-error">
          <p>{error}</p>
          <button className="btn-primary" onClick={() => { failedRef.current = -1; startedRef.current = false; setAttempt(0); setRetry((r) => r + 1); }}>Tentar novamente</button>
          {native
            ? <button className="btn-ghost" onClick={() => { failedRef.current = -1; startedRef.current = false; setAttempt(0); setError(''); setForceNative(false); setForceWeb(true); }}>Tentar player reserva</button>
            : !!beePlayer()?.load && <button className="btn-ghost" onClick={() => { failedRef.current = -1; startedRef.current = false; setAttempt(0); setError(''); setForceWeb(false); setForceNative(true); }}>Tentar player nativo</button>}
        </div>
      )}
      <div className="player-top">
        <button className="player-back" onClick={onClose}>{UI_ICONS.back}<span>Voltar</span></button>
        {item.logo && <img className="player-logo" src={item.logo} alt="" />}
        <span className="player-title">{item.name}
          {qualityOf(item.name) && <em className={`player-quality q-${qualityOf(item.name)!.toLowerCase()}`}>{qualityOf(item.name)}</em>}
          {item.kind === 'live' && <em className="player-live">● AO VIVO</em>}
        </span>
        <LiveClock className="header-clock player-clock" />
      </div>
      {panel === 'quality' && (
        <div className="player-panel">
          <h4>Qualidade{videoSize ? ` · agora ${videoSize}` : ''}</h4>
          {native && <p className="hint">Player nativo ativo: decodifica 4K/HEVC, MKV e TS direto no aparelho.</p>}
          {levels.length > 1 ? (
            <>
              <button className={quality === -1 ? 'panel-item active' : 'panel-item'} onClick={() => selectQuality(-1)}>
                <b>Automático</b>
                <small className="panel-item-desc">{currentHeight ? `Agora em ${currentHeight}p, ajusta sozinho pela internet` : 'Ajusta sozinho pela internet'}</small>
              </button>
              {levels.map((l) => (
                <button key={l.index} className={quality === l.index ? 'panel-item active' : 'panel-item'}
                  onClick={() => selectQuality(l.index)}>
                  <b>{l.height ? `${l.height}p` : `${l.width}×${l.height}`}{currentLevel === l.index ? ' · atual' : ''}</b>
                  {l.bitrate ? <small className="panel-item-desc">{(l.bitrate / 1_000_000).toFixed(1).replace('.', ',')} Mbps</small> : null}
                </button>
              ))}
              <p className="hint">Qualidade maior usa mais internet. Se travar, volta pro Automático ou escolhe uma menor.</p>
            </>
          ) : copies.length > 1 ? (
            <>
              {copies.map((c) => (
                <button key={c.id + c.url} className={c.url === item.url ? 'panel-item active' : 'panel-item'}
                  onClick={() => switchCopy(c)}>
                  <b>{copyLabel(c)}{c.url === item.url ? ' · atual' : ''}</b>
                  <small className="panel-item-desc">{c.category}</small>
                </button>
              ))}
              <p className="hint">Achei {copies.length} cópias deste título nas tuas listas. Trocar mantém a posição.
                Qualidade menor economiza internet e trava menos; maior deixa a imagem mais limpa.</p>
            </>
          ) : (
            <p className="hint">Teu painel só mandou <b>uma cópia</b> deste título
              {videoSize ? <> em <b>{videoSize}</b></> : ''}, então não tem outra resolução pra trocar —
              nenhum app consegue inventar pixel que o servidor não enviou.
              Usa a ferramenta de imagem aqui embaixo pra deixar mais nítido ou mais suave.</p>
          )}
          <h4 className="panel-subtitle">Ferramenta de imagem</h4>
          <div className="chips">
            {IMAGE_PRESETS.map((preset) => (
              <button key={preset.id} className={image.preset === preset.id ? 'chip active' : 'chip'}
                onClick={() => onImageChange({ ...image, preset: preset.id, ...preset.values })}>{preset.label}</button>
            ))}
          </div>
          <p className="hint">Nítido reforça detalhe, Suave tira ruído de imagem granulada, Cinema dá contraste de filme.
            Isso mexe no visual, não muda a resolução do arquivo nem o gasto de internet.</p>
        </div>
      )}
      {panel === 'audio' && (
        <div className="player-panel player-panel-wide">
          <h4>Som do aparelho</h4>
          <label className="image-slider">Volume do celular/TV: {deviceVol ?? '—'}%
            <input type="range" min={0} max={100} step={1} value={deviceVol ?? 50}
              onChange={(e) => setDeviceVolume(Number(e.target.value))} />
          </label>
          <div className="chips">
            {EQ_PRESETS.map((preset) => (
              <button key={preset.id} className={audio.preset === preset.id ? 'chip active' : 'chip'}
                onClick={() => applyEqPreset(preset.id)}>{preset.name}</button>
            ))}
            {audio.preset === 'manual' && <span className="chip active">Manual</span>}
          </div>
          <h4 className="panel-subtitle">Equalizador</h4>
          {EQ_FREQS.map((freq, i) => (
            <label key={freq} className="eq-row">
              <span>{freq}</span>
              <input type="range" min={-12} max={12} step={1} value={audio.bands[i] ?? 0}
                onChange={(e) => setBand(i, Number(e.target.value))} />
              <b>{(audio.bands[i] ?? 0) > 0 ? '+' : ''}{audio.bands[i] ?? 0} dB</b>
            </label>
          ))}
          <label className="eq-row"><span>Grave extra</span>
            <input type="range" min={0} max={100} step={5} value={audio.bass}
              onChange={(e) => onAudioChange({ ...audio, preset: 'manual', bass: Number(e.target.value) })} />
            <b>{audio.bass}%</b></label>
          <label className="eq-row"><span>Som ambiente</span>
            <input type="range" min={0} max={100} step={5} value={audio.surround}
              onChange={(e) => onAudioChange({ ...audio, preset: 'manual', surround: Number(e.target.value) })} />
            <b>{audio.surround}%</b></label>
          <label className="eq-row"><span>Volume turbinado</span>
            <input type="range" min={0} max={100} step={5} value={audio.loudness}
              onChange={(e) => onAudioChange({ ...audio, preset: 'manual', loudness: Number(e.target.value) })} />
            <b>{audio.loudness}%</b></label>
          <button className="btn-ghost" onClick={() => applyEqPreset('normal')}>Zerar equalizador</button>
          <button className="btn-ghost" onClick={() => cycleTrack('audio')}>Trocar faixa de áudio</button>
          <p className="hint">{eqStatus === 'ok'
            ? 'Equalizador nativo do aparelho ativo — vale pra qualquer canal/filme, o painel não bloqueia. Fica salvo.'
            : eqStatus === 'browser'
              ? 'No navegador o equalizador do aparelho não existe; no APK ele mexe no som do celular/TV de verdade.'
              : 'Este aparelho não liberou o equalizador nativo; o volume do aparelho acima continua funcionando.'}</p>
        </div>
      )}
      {panel === 'cc' && (
        <div className="player-panel player-panel-wide">
          <h4>Legendas</h4>
          {subTracks.length > 0 ? (
            <>
              <button className={subTrackSel === -1 && !cues.length ? 'panel-item active' : 'panel-item'}
                onClick={() => selectSubTrack(-1)}><b>Desligada</b></button>
              {subTracks.map((t) => (
                <button key={t.id} className={subTrackSel === t.id ? 'panel-item active' : 'panel-item'}
                  onClick={() => selectSubTrack(t.id)}>
                  <b>{t.label}</b>
                  <small className="panel-item-desc">Legenda que veio dentro do vídeo{t.lang ? ` · ${t.lang}` : ''}</small>
                </button>
              ))}
            </>
          ) : (
            <p className="hint">Este vídeo não trouxe legenda embutida do painel.
              Carrega um arquivo de legenda (.srt ou .vtt) do aparelho ou cola o link de uma legenda aqui embaixo que ela aparece no vídeo.</p>
          )}
          {cueName && <p className="hint">Legenda carregada: <b>{cueName}</b> ({cues.length.toLocaleString('pt-BR')} falas)
            {' '}<button className="link-btn" onClick={() => { setCues([]); setCueName(''); setSubMsg(''); }}>remover</button></p>}
          <button className="btn-primary sub-auto-btn" disabled={subSearching} onClick={() => void autoSubtitle()}>
            {subSearching ? 'Procurando legenda…' : 'Buscar legenda automática (português)'}
          </button>
          <div className="sub-url-row">
            <input placeholder="Chave OpenSubtitles (opcional, grátis no site deles)" value={subKey}
              onChange={(e) => { setSubKey(e.target.value); localStorage.setItem('bee-subkey', e.target.value); }}
              autoCapitalize="none" autoCorrect="off" />
          </div>
          <label className="btn-ghost sub-file-btn">Carregar legenda do aparelho (.srt/.vtt)
            <input type="file" accept=".srt,.vtt,text/plain" hidden
              onChange={async (e) => {
                const f = e.target.files?.[0]; if (!f) return;
                await loadSubtitleText(await f.text(), f.name);
              }} />
          </label>
          <div className="sub-url-row">
            <input placeholder="Link da legenda (.srt/.vtt)" value={subUrl}
              onChange={(e) => setSubUrl(e.target.value)} inputMode="url" autoCapitalize="none" />
            <button className="btn-primary" onClick={async () => {
              if (!subUrl.trim()) return;
              setSubMsg('Baixando legenda…');
              try {
                const r = await fetchText(withScheme(subUrl.trim()), 20000);
                if (!r.ok) throw new Error('link não respondeu');
                await loadSubtitleText(r.text, 'legenda do link');
              } catch { setSubMsg('Não consegui baixar essa legenda. Confere o link ou carrega o arquivo do aparelho.'); }
            }}>Buscar</button>
          </div>
          <h4 className="panel-subtitle">Tamanho da legenda</h4>
          <div className="chips">
            {([['p', 'Pequena'], ['m', 'Média'], ['g', 'Grande']] as const).map(([id, label]) => (
              <button key={id} className={audio.subSize === id ? 'chip active' : 'chip'}
                onClick={() => onAudioChange({ ...audio, subSize: id })}>{label}</button>
            ))}
            <button className={audio.subBg ? 'chip active' : 'chip'}
              onClick={() => onAudioChange({ ...audio, subBg: !audio.subBg })}>Fundo preto</button>
          </div>
          {subMsg && <p className="hint">{subMsg}</p>}
        </div>
      )}
      {panel === 'cast' && (
        <div className="player-panel">
          <h4>Transmitir pra TV</h4>
          {casting.connected ? (
            <>
              <p className="hint">Transmitindo{casting.device ? ` pra ${casting.device}` : ''} pelo Chromecast.</p>
              <button className="panel-item" onClick={() => {
                void (window as any).Capacitor?.Plugins?.BeeCast?.castToggle?.().catch(() => {});
              }}><b>{casting.playing ? 'Pausar na TV' : 'Continuar na TV'}</b></button>
              <button className="panel-item" onClick={() => {
                void (window as any).Capacitor?.Plugins?.BeeCast?.castStop?.().catch(() => {});
                setCasting({ connected: false, playing: false, device: '' });
              }}><b>Parar transmissão</b></button>
            </>
          ) : (
            <button className="panel-item" onClick={async () => {
              const plugin = (window as any).Capacitor?.Plugins?.BeeCast;
              if (!plugin?.castStart) { setAudioMsg('Chromecast direto funciona no APK instalado no celular.'); return; }
              setAudioMsg('Procurando Chromecast na rede… escolhe tua TV na lista.');
              try {
                await plugin.castStart({ url: item.url, title: item.name, poster: item.logo ?? '', live: item.kind === 'live' });
              } catch (e: any) {
                setAudioMsg(`Não consegui iniciar o Chromecast: ${e?.message ?? 'erro'}. Confere se a TV tá ligada e no mesmo Wi-Fi.`);
              }
            }}>
              <b>Chromecast direto</b>
              <small className="panel-item-desc">Manda direto do app pra TV/Chromecast, sem passar por outro player. Filme MKV/HEVC pode não tocar no Chromecast — aí usa o VLC abaixo.</small>
            </button>
          )}
          <button className="panel-item" onClick={async () => {
            const plugin = (window as any).Capacitor?.Plugins?.BeeCast;
            if (plugin?.openExternal) {
              const r = await plugin.openExternal({ url: item.url, title: item.name }).catch(() => null);
              setAudioMsg(r?.ok ? '' : 'Nenhum player externo encontrado. Instala o VLC (grátis) e tenta de novo.');
            } else setAudioMsg('Isso funciona no APK instalado no celular.');
          }}>
            <b>Abrir no VLC / outro player</b>
            <small className="panel-item-desc">Lá dentro toca no ícone de transmitir e manda pra Chromecast ou TV da rede. Melhor caminho pra filme e série.</small>
          </button>
          <button className="panel-item" onClick={async () => {
            const plugin = (window as any).Capacitor?.Plugins?.BeeCast;
            if (plugin?.castSettings) await plugin.castSettings().catch(() => {});
            else setAudioMsg('Isso funciona no APK instalado no celular.');
          }}>
            <b>Transmitir a tela do celular</b>
            <small className="panel-item-desc">Abre o Smart View / Transmitir do Android e espelha o app inteiro na TV. Bom pra canal ao vivo.</small>
          </button>
          <button className="panel-item" onClick={async () => {
            try { await navigator.clipboard.writeText(item.url); setAudioMsg('Link do stream copiado. Cola num player da TV ou manda pra quem tu quiser.'); }
            catch { setAudioMsg('Não consegui copiar neste aparelho.'); }
          }}>
            <b>Copiar link do stream</b>
            <small className="panel-item-desc">Pra colar direto num player da Smart TV.</small>
          </button>
          {audioMsg && <p className="hint">{audioMsg}</p>}
          <p className="hint">A TV e o celular precisam estar no mesmo Wi-Fi.</p>
        </div>
      )}
      {panel === 'format' && (
        <div className="player-panel">
          <h4>Formato do vídeo</h4>
          {ASPECTS.map((a) => (
            <button key={a.id} className={(image.aspect ?? 'original') === a.id ? 'panel-item active' : 'panel-item'}
              onClick={() => onImageChange({ ...image, aspect: a.id })}>
              <b>{a.name}</b>
              <small className="panel-item-desc">{a.desc}</small>
            </button>
          ))}
          <p className="hint">Fica salvo pros próximos vídeos. Se ficar estranho, volta pro Original.</p>
        </div>
      )}
      {panel === 'image' && (
        <div className="player-panel">
          <h4>Melhorar imagem</h4>
          <div className="chips">
            {IMAGE_PRESETS.map((preset) => (
              <button key={preset.id} className={image.preset === preset.id ? 'chip active' : 'chip'}
                onClick={() => onImageChange({ ...image, preset: preset.id, ...preset.values })}>{preset.label}</button>
            ))}
          </div>
          {([['brightness', 'Brilho', 50, 150], ['contrast', 'Contraste', 50, 150],
             ['saturation', 'Cor', 0, 200], ['sharpness', 'Nitidez', 0, 100]] as const).map(([key, label, min, max]) => (
            <label key={key} className="image-slider">{label}: {image[key]}
              <input type="range" min={min} max={max} value={image[key]}
                onChange={(e) => setImage({ [key]: Number(e.target.value) })} />
            </label>
          ))}
          <button className="btn-ghost" onClick={() => onImageChange({ ...defaultImage, aspect: image.aspect })}>Restaurar original</button>
          {native
              ? <p className="hint">No player nativo o brilho/cor/nitidez da página não se aplicam ao vídeo. Formato e qualidade continuam valendo.</p>
              : <p className="hint">Os ajustes ficam salvos para os próximos vídeos. Nitidez alta em stream fraco pode deixar a imagem áspera.</p>}
        </div>
      )}
      <div className="player-controls"
        onPointerUp={(e) => {
          const btn = (e.target as HTMLElement).closest('button');
          if (btn) window.setTimeout(() => btn.blur(), 60);
        }}>
        {item.kind !== 'live' && duration > 0 && (
          <input type="range" min={0} max={duration} value={time} className="seek"
            style={{ background: `linear-gradient(90deg, var(--accent) ${(time / duration) * 100}%, rgba(255,255,255,.28) ${(time / duration) * 100}%)` }}
            onChange={(e) => seekTo(Number(e.target.value))} />
        )}
        <div className="controls-row">
          <button className="ctl-main" aria-label={playing ? 'Pausar' : 'Reproduzir'} onClick={toggle}>{playing ? UI_ICONS.pause : UI_ICONS.play}</button>
          {idx >= 0 && <>
            <button aria-label="Canal anterior" title="Canal anterior" onClick={() => onSwitch(liveChannels[(idx - 1 + liveChannels.length) % liveChannels.length])}>{UI_ICONS.prev}</button>
            <button aria-label="Próximo canal" title="Próximo canal" onClick={() => onSwitch(liveChannels[(idx + 1) % liveChannels.length])}>{UI_ICONS.next}</button>
          </>}
          <span className="ctl-time">{item.kind === 'live' ? '● AO VIVO' : `${fmtClock(time)} / ${fmtClock(duration)}`}</span>
          <span className="ctl-volume">{UI_ICONS.volume}
            <input type="range" min={0} max={1} step={0.05} value={volume} className="volume" aria-label="Volume"
              onChange={(e) => {
                const v = Number(e.target.value); setVolume(v);
                if (native) void beePlayer().setVolume({ volume: v }).catch(() => {});
                else if (videoRef.current) videoRef.current.volume = v;
              }} />
          </span>
          <span className="ctl-spacer" />
          <button className={panel === 'quality' ? 'ctl-on' : ''} title="Qualidade da imagem" onClick={() => setPanel(panel === 'quality' ? null : 'quality')}>{UI_ICONS.monitor}<span>{qualityLabel}</span></button>
          <button className={panel === 'format' ? 'ctl-on' : ''} title="Formato e proporção do vídeo"
            onClick={() => setPanel(panel === 'format' ? null : 'format')}>
            {UI_ICONS.aspect}<span>{ASPECTS.find((a) => a.id === (image.aspect ?? 'original'))?.name ?? 'Original'}</span>
          </button>
          <button className={panel === 'image' ? 'ctl-on' : ''} title="Melhorar imagem" onClick={() => setPanel(panel === 'image' ? null : 'image')}>{UI_ICONS.sliders}<span>Imagem</span></button>
          <button className={panel === 'audio' ? 'ctl-on' : ''} title="Som do aparelho e equalizador"
            onClick={() => setPanel(panel === 'audio' ? null : 'audio')}>
            {UI_ICONS.volume}<span>{audio.preset === 'normal' ? 'Áudio'
              : EQ_PRESETS.find((x) => x.id === audio.preset)?.name ?? 'Manual'}</span>
          </button>
          <button className={subTrackSel >= 0 || cues.length ? 'ctl-cc on' : 'ctl-cc'} title="Legendas"
            onClick={() => setPanel(panel === 'cc' ? null : 'cc')}>CC</button>
          <button className={panel === 'cast' ? 'ctl-on' : ''} aria-label="Transmitir pra TV" title="Transmitir pra TV"
            onClick={() => setPanel(panel === 'cast' ? null : 'cast')}>{UI_ICONS.cast}</button>
          <button aria-label="Tela cheia" title="Tela cheia (F)" onClick={fullscreen}>{UI_ICONS.expand}</button>
        </div>
      </div>
    </div>
  );
}


type LoginType = 'm3u' | 'fastocloud' | 'ezserver' | 'xtream';
const LOGIN_OPTIONS: { id: LoginType; badge: string; label: string; title: string; serverHint: string }[] = [
  { id: 'xtream', badge: 'XC', label: 'XTREAM CODES API', title: 'XTREAM CODES COMPATIBLE API', serverHint: 'Endereço do servidor (URL da API XC)' },
  { id: 'ezserver', badge: 'EZ', label: 'EZHOMETECH API', title: 'EZHOMETECH SERVER API', serverHint: 'Endereço do servidor EZServer' },
  { id: 'fastocloud', badge: 'FC', label: 'FASTOCLOUD', title: 'FASTOCLOUD LOGIN', serverHint: 'Servidor FastoCloud' },
  { id: 'm3u', badge: 'M3U', label: 'M3U URL', title: 'M3U STREAM ADDRESS', serverHint: 'URL da lista M3U' },
];

function LoginGate({ savedAccounts, onEnterSaved, connect, connectFile }: {
  savedAccounts: { name: string; type: string; username?: string }[];
  onEnterSaved: () => void;
  connect: (s: Source) => Promise<void>; connectFile: (f: File, name: string) => Promise<void>;
}) {
  const [type, setType] = useState<LoginType>('xtream');
  const [screen, setScreen] = useState<'panel' | 'form' | 'accounts'>('panel');
  const [showPass, setShowPass] = useState(false);
  const [info, setInfo] = useState('');
  const [name, setName] = useState('');
  const [url, setUrl] = useState('');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => { document.querySelector<HTMLElement>('.panel-row')?.focus(); }, []);

  async function submit() {
    if (busy) return;
    setError(''); setBusy(true);
    try {
      if (type === 'm3u') {
        if (!url.trim()) throw new Error('Cole a URL da lista M3U ou importe o arquivo.');
        await connect({ id: uid(), name: name.trim() || 'Minha lista M3U', type: 'm3u-url', url: url.trim(), addedAt: Date.now() });
      } else {
        if (!url.trim() || !username.trim() || !password) throw new Error('Preencha servidor, usuário e senha.');
        await connect({ id: uid(), name: name.trim() || `Minha conta ${SOURCE_LABELS[type]}`,
          type, url: url.trim(), username: username.trim(), password: password.trim(), addedAt: Date.now() });
      }
    } catch (e: any) {
      setError(e?.message ?? 'Não foi possível conectar. Confira os dados e tente de novo.');
    } finally { setBusy(false); }
  }

  const current = LOGIN_OPTIONS.find((o) => o.id === type)!;
  const field = (icon: React.ReactNode, input: React.ReactNode) => (
    <div className="gate-field"><span>{icon}</span>{input}</div>
  );

  return (
    <div className="gate">
      <div className="gate-center">
        <img className="gate-logo" src="logo.jpg" alt="BEE TV" />
        <div className="gate-brand"><small>BUMBLEE</small>BEE <em>TV</em></div>

        {screen === 'panel' && (
          <>
            <p className="gate-title"><small>SELECT PANEL TYPE</small>SELECIONA O TIPO DE PAINEL</p>
            <div className="panel-list">
              {LOGIN_OPTIONS.map((o) => (
                <button key={o.id} className={type === o.id ? 'panel-row active' : 'panel-row'}
                  onClick={() => { setType(o.id); setError(''); setInfo(''); setScreen('form'); }}>
                  <span className="panel-badge">{o.badge}</span>
                  <span className="panel-label">{o.label}</span>
                  {type === o.id && <span className="panel-check">✓</span>}
                </button>
              ))}
              <button className="panel-row" onClick={() => { setError(''); setInfo(''); setScreen('accounts'); }}>
                <span className="panel-badge panel-badge-icon">{UI_ICONS.user}</span>
                <span className="panel-label">CONTAS SALVAS{savedAccounts.length ? ` (${savedAccounts.length})` : ''}</span>
              </button>
            </div>
          </>
        )}

        {screen === 'accounts' && (
          <div className="account-manager">
            <div className="account-manager-head">
              <span>Gerenciar contas</span>
              <div className="account-add-row">
                {([['m3u', '+M3U'], ['fastocloud', '+FASTOCLOUD'], ['ezserver', '+EZSERVER'], ['xtream', '+XTREAM CODES']] as [LoginType, string][]).map(([t, label]) => (
                  <button key={t} onClick={() => { setType(t); setError(''); setScreen('form'); }}>{label}</button>
                ))}
              </div>
            </div>
            {savedAccounts.length === 0
              ? <p className="gate-info">Nenhuma conta salva ainda. Usa um dos botões acima pra adicionar.</p>
              : savedAccounts.map((a, i) => (
                <button key={i} className="account-row" onClick={onEnterSaved}>
                  <span className="account-row-name">{a.name} <em>({a.type})</em> <b className="in-use">(em uso · juntada)</b></span>
                  {a.username && <small>Usuário: {a.username}</small>}
                </button>
              ))}
            <p className="gate-info">Todas as contas entram juntas no app, sem conteúdo repetido. Toca numa conta pra entrar.</p>
            <button className="gate-back" onClick={() => setScreen('panel')}>{UI_ICONS.back} Voltar</button>
          </div>
        )}

        {screen === 'form' && (
          <>
            <p className="gate-title">{current.title}</p>
            <div className="gate-form">
              {type === 'm3u' ? (
                <>
                  {field(UI_ICONS.monitor, <input value={url} onChange={(e) => setUrl(e.target.value)}
                    placeholder="URL da lista M3U" inputMode="url" autoCapitalize="none" />)}
                  {field(UI_ICONS.tag, <input value={name} onChange={(e) => setName(e.target.value)}
                    placeholder="Nome da lista (opcional)" />)}
                </>
              ) : (
                <>
                  {field(UI_ICONS.monitor, <input value={url} onChange={(e) => setUrl(e.target.value)}
                    placeholder={current.serverHint} inputMode="url" autoCapitalize="none" />)}
                  {field(UI_ICONS.user, <input value={username} onChange={(e) => setUsername(e.target.value)}
                    placeholder="Usuário" autoComplete="username" autoCapitalize="none" />)}
                  <div className="gate-field"><span>{UI_ICONS.lock}</span>
                    <input type={showPass ? 'text' : 'password'} value={password}
                      onChange={(e) => setPassword(e.target.value)}
                      placeholder="Senha" autoComplete="current-password" />
                    <button className="gate-eye" aria-label="Mostrar senha"
                      onClick={() => setShowPass(!showPass)}>{showPass ? UI_ICONS.eyeOff : UI_ICONS.eye}</button>
                  </div>
                  {field(UI_ICONS.tag, <input value={name} onChange={(e) => setName(e.target.value)}
                    placeholder="Nome da conta (opcional)" />)}
                </>
              )}
              <button className="gate-signin" disabled={busy} onClick={submit}>
                {busy ? 'CONECTANDO…' : 'SIGN IN'}
              </button>
              {type === 'm3u' && (
                <label className="gate-file">{UI_ICONS.folder} Importar arquivo .m3u do aparelho
                  <input type="file" accept=".m3u,.m3u8,text/plain" hidden
                    onChange={async (e) => {
                      const f = e.target.files?.[0]; if (!f) return;
                      setError(''); setBusy(true);
                      try { await connectFile(f, name.trim()); }
                      catch (err: any) { setError(err?.message ?? 'Arquivo inválido.'); }
                      finally { setBusy(false); }
                    }} />
                </label>
              )}
            </div>
            <button className="gate-back" onClick={() => setScreen('panel')}>{UI_ICONS.back} Trocar tipo de painel</button>
          </>
        )}

        {error && <div className="login-error">{error}</div>}
        {info && <p className="gate-info">{info}</p>}
      </div>
      <button className="gate-gear" aria-label="Configurações"
        onClick={() => setInfo('As configurações ficam dentro do app, depois de entrar: qualidade, imagem, contas e perfis.')}>
        {UI_ICONS.gear}<small>CONFIG</small>
      </button>
    </div>
  );
}

function Settings({ state, setState, items, mergedCount, setItems, loadSource, setToast, setLoading, goTab, onLogout }: {
  state: AppState; setState: React.Dispatch<React.SetStateAction<AppState>>;
  items: ContentItem[]; mergedCount: number; setItems: React.Dispatch<React.SetStateAction<ContentItem[]>>;
  loadSource: (s: Source, announce?: boolean) => Promise<number>; setToast: (s: string) => void; setLoading: (s: string) => void;
  goTab: (t: Tab) => void; onLogout: () => void;
}) {
  const scrollTo = (id: string) => document.getElementById(id)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  async function speedTest() {
    const src = state.sources.find((x) => x.url);
    if (!src?.url) return setToast('Nenhuma conta com servidor pra testar.');
    const base = /^https?:\/\//i.test(src.url) ? src.url : `http://${src.url}`;
    setToast('Testando conexão com o servidor…');
    const t0 = performance.now();
    try {
      await fetch(base, { mode: 'no-cors', cache: 'no-store' });
      const ms = Math.round(performance.now() - t0);
      setToast(`Servidor respondeu em ${ms} ms ${ms < 400 ? '(ótimo)' : ms < 1200 ? '(bom)' : '(lento — pode travar)'}.`);
    } catch { setToast('Não consegui alcançar o servidor agora. Confere tua internet.'); }
  }
  function exportBackup() {
    const blob = new Blob([JSON.stringify(state, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'bumblebee-tv-backup.json';
    a.click();
    URL.revokeObjectURL(a.href);
    setToast('Backup exportado (contas, favoritos, histórico e ajustes). Guarda esse arquivo — ele tem tuas senhas.');
  }
  async function importBackup(file: File) {
    try {
      const data = JSON.parse(await file.text());
      if (!data || !Array.isArray(data.sources)) throw new Error('arquivo inválido');
      setState((s) => ({ ...s, ...data }));
      setToast('Backup restaurado. Atualiza o conteúdo pra recarregar as contas.');
    } catch { setToast('Esse arquivo não é um backup válido do BUMBLEE BEE TV.'); }
  }
  const [mode, setMode] = useState<'m3u' | 'xtream' | 'fastocloud' | 'ezserver'>('m3u');
  const [name, setName] = useState('');
  const [url, setUrl] = useState('');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [epgUrl, setEpgUrl] = useState('');
  const [profileName, setProfileName] = useState('');

  async function addM3uUrl() {
    if (!url.trim()) return setToast('Informe a URL da lista M3U.');
    const src: Source = { id: uid(), name: name || 'Minha lista M3U', type: 'm3u-url', url: url.trim(), epgUrl: epgUrl.trim() || undefined, addedAt: Date.now() };
    try {
      const n = await loadSource(src);
      if (n) { setState((s) => ({ ...s, sources: [...s.sources, src] })); setUrl(''); setName(''); }
    } catch (e: any) { setToast(e.message); }
  }

  async function addM3uFile(file: File) {
    const src: Source = { id: uid(), name: name || file.name.replace(/\.m3u8?$/i, ''), type: 'm3u-file', epgUrl: epgUrl.trim() || undefined, addedAt: Date.now() };
    setLoading('Lendo arquivo…');
    try {
      const loaded = parseM3U(await file.text(), src.id);
      setItems((prev) => [...prev.filter((i) => i.sourceId !== src.id), ...loaded]);
      setState((s) => ({ ...s, sources: [...s.sources, src] }));
      setToast(`${src.name}: ${loaded.length} itens importados. Arquivos locais precisam ser reimportados ao reabrir o app.`);
    } catch (e: any) { setToast(e.message); } finally { setLoading(''); }
  }

  async function addXtream() {
    if (!url.trim() || !username.trim() || !password) return setToast('Preencha servidor, usuário e senha.');
    const panelType = mode === 'm3u' ? 'xtream' : mode;
    const src: Source = { id: uid(), name: name || `Minha conta ${SOURCE_LABELS[panelType]}`, type: panelType, url: url.trim(), username: username.trim(), password, epgUrl: epgUrl.trim() || undefined, addedAt: Date.now() };
    try {
      setLoading(`Validando conexão ${SOURCE_LABELS[panelType]}…`);
      const info = await validateXtream({ server: src.url!, username: src.username!, password });
      setToast(`Conexão válida (${info.status})${info.expDate ? `, vence em ${info.expDate.toLocaleDateString('pt-BR')}` : ''}. Carregando conteúdo…`);
      const n = await loadSource(src);
      if (n) { setState((s) => ({ ...s, sources: [...s.sources, src] })); setPassword(''); }
    } catch (e: any) { setToast(e.message); } finally { setLoading(''); }
  }

  function removeSource(src: Source) {
    setState((s) => ({ ...s, sources: s.sources.filter((x) => x.id !== src.id) }));
    setItems((prev) => prev.filter((i) => i.sourceId !== src.id));
    setToast(`Fonte "${src.name}" removida.`);
  }

  const tiles: { icon: ReactNode; label: string; action: () => void }[] = [
    { icon: <img src="logo.jpg" alt="" className="tile-logo" />, label: 'App', action: () => setToast('BUMBLEE BEE TV — preto, amarelo e a tua abelha.') },
    { icon: UI_ICONS.user, label: 'Conta', action: () => goTab('account') },
    { icon: UI_ICONS.expand, label: 'Player', action: () => scrollTo('cfg-player') },
    { icon: UI_ICONS.play, label: 'Reprodução', action: () => scrollTo('cfg-player') },
    { icon: UI_ICONS.monitor, label: 'Tipo de stream', action: () => setToast('O app tenta HLS, TS e sem extensão sozinho até abrir o canal.') },
    { icon: UI_ICONS.download ?? UI_ICONS.refresh, label: 'Atualizar app',
      action: () => window.dispatchEvent(new Event('bee-check-update')) },
    { icon: UI_ICONS.cast, label: 'Atualizar pelo Wi-Fi',
      action: () => window.dispatchEvent(new Event('bee-lan-update')) },
    { icon: UI_ICONS.refresh, label: 'Atualizar conteúdo', action: () => { for (const src of state.sources) void loadSource(src, false).catch(() => {}); } },
    { icon: UI_ICONS.gauge, label: 'Teste de conexão', action: () => void speedTest() },
    { icon: UI_ICONS.cloud, label: 'Backup', action: exportBackup },
    { icon: UI_ICONS.palette, label: 'Temas', action: () => goTab('themes') },
    { icon: UI_ICONS.globe, label: 'Idioma', action: () => setToast('Idioma: Português (Brasil).') },
    { icon: UI_ICONS.trash, label: 'Limpar cache', action: () => {
        void cacheClear().then(() => setToast('Cache do catálogo limpo. Na próxima abertura ele baixa tudo de novo.'));
      } },
    { icon: UI_ICONS.trash, label: 'Limpar dados', action: () => scrollTo('cfg-dados') },
    { icon: UI_ICONS.plus, label: 'Juntar lista', action: () => scrollTo('cfg-contas') },
    { icon: UI_ICONS.logout, label: 'Sair', action: onLogout },
  ];
  return (
    <div className="settings">
      <h2>CONFIGURAÇÕES</h2>
      <div className="settings-tiles">
        {tiles.map((t) => (
          <button key={t.label} className="settings-tile" onClick={t.action}>
            <span>{t.icon}</span>{t.label}
          </button>
        ))}
        <label className="settings-tile">
          <span>{UI_ICONS.upload}</span>Restaurar backup
          <input type="file" accept="application/json,.json" hidden
            onChange={(e) => { const f = e.target.files?.[0]; if (f) void importBackup(f); }} />
        </label>
      </div>
      <section id="cfg-contas">
        <h3>Juntar listas e contas</h3>
        <p className="hint">Adiciona quantas listas/contas quiser: o conteúdo de todas aparece junto no app,
          e o que estiver repetido em mais de uma lista aparece <b>uma vez só</b> (fica a melhor cópia).
          {items.length > mergedCount && <> Agora: {items.length.toLocaleString('pt-BR')} itens nas listas → {mergedCount.toLocaleString('pt-BR')} sem repetir ({(items.length - mergedCount).toLocaleString('pt-BR')} repetidos escondidos).</>}</p>
        <p className="hint">Use somente listas e contas que você está autorizado a acessar. As credenciais ficam salvas apenas neste aparelho e são enviadas somente ao servidor que você informar.</p>
        <div className="chips">
          <button className={mode === 'm3u' ? 'chip active' : 'chip'} onClick={() => setMode('m3u')}>+ M3U</button>
          <button className={mode === 'fastocloud' ? 'chip active' : 'chip'} onClick={() => setMode('fastocloud')}>+ FastoCloud</button>
          <button className={mode === 'ezserver' ? 'chip active' : 'chip'} onClick={() => setMode('ezserver')}>+ EZServer</button>
          <button className={mode === 'xtream' ? 'chip active' : 'chip'} onClick={() => setMode('xtream')}>+ Xtream Codes</button>
        </div>
        <label>Nome da fonte<input value={name} onChange={(e) => setName(e.target.value)} placeholder="Ex.: Minha TV" /></label>
        {mode === 'm3u' ? (
          <>
            <label>URL da lista M3U<input value={url} onChange={(e) => setUrl(e.target.value)} placeholder="https://servidor/lista.m3u" /></label>
            <label>URL do EPG (XMLTV, opcional)<input value={epgUrl} onChange={(e) => setEpgUrl(e.target.value)} placeholder="https://servidor/epg.xml" /></label>
            <div className="hero-actions">
              <button className="btn-primary" onClick={addM3uUrl}>Adicionar por URL</button>
              <label className="btn-ghost file-btn">Importar arquivo .m3u
                <input type="file" accept=".m3u,.m3u8,text/plain" hidden
                  onChange={(e) => e.target.files?.[0] && addM3uFile(e.target.files[0])} />
              </label>
            </div>
          </>
        ) : (
          <>
            <label>Servidor<input value={url} onChange={(e) => setUrl(e.target.value)} placeholder="http://servidor:porta" /></label>
            <label>Usuário<input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" /></label>
            <label>Senha<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" /></label>
            <label>URL do EPG (XMLTV, opcional)<input value={epgUrl} onChange={(e) => setEpgUrl(e.target.value)} placeholder="Deixe vazio para usar o guia do servidor quando houver" /></label>
            <button className="btn-primary" onClick={addXtream}>Validar e conectar</button>
          </>
        )}
      </section>

      <section>
        <h3>Minhas listas e contas ({state.sources.length})</h3>
        <div className="hero-actions" style={{ margin: '0 0 8px' }}>
          <button className="btn-ghost" onClick={onLogout}>⇄ Trocar de conta / voltar pra tela inicial</button>
        </div>
        {state.sources.length === 0 && <p className="hint">Nenhuma fonte adicionada. Volte pra tela inicial e entre com M3U, FastoCloud, EZServer ou Xtream Codes.</p>}
        {state.sources.map((src) => (
          <div key={src.id} className="source-row">
            <span><b>{src.name}</b> — {SOURCE_LABELS[src.type]} • {items.filter((i) => i.sourceId === src.id).length} itens</span>
            <span>
              {src.type !== 'm3u-file' && <button className="btn-ghost" onClick={() => loadSource(src).catch((e) => setToast(e.message))}>Recarregar</button>}
              <button className="btn-ghost danger" onClick={() => removeSource(src)}>Remover</button>
            </span>
          </div>
        ))}
      </section>

      <section id="cfg-player">
        <h3>Reprodução</h3>
        <label>Player
          <select value={state.settings.playerEngine ?? 'screen'} onChange={(e) => setState((s) => ({ ...s, settings: { ...s.settings, playerEngine: e.target.value as 'screen' | 'web' | 'native' } }))}>
            <option value="screen">Nativo em tela cheia (estilo XCIPTV — recomendado)</option>
            <option value="web">Reserva (o da v4.3)</option>
            <option value="native">Nativo atrás da interface (experimental)</option>
          </select>
        </label>
        <label>Buffer
          <select value={state.settings.buffer} onChange={(e) => setState((s) => ({ ...s, settings: { ...s.settings, buffer: e.target.value as AppState['settings']['buffer'] } }))}>
            <option value="low">Baixo (troca de canal rápida)</option>
            <option value="normal">Normal</option>
            <option value="high">Alto (conexão instável)</option>
          </select>
        </label>
        <label className="check"><input type="checkbox" checked={state.settings.autoplayNext}
          onChange={(e) => setState((s) => ({ ...s, settings: { ...s.settings, autoplayNext: e.target.checked } }))} /> Reproduzir automaticamente</label>
        <p className="hint">BUMBLEE BEE TV v8.0 • Idioma: português brasileiro</p>
      </section>

      <section>
        <h3>Perfis locais</h3>
        <div className="chips">
          {state.profiles.map((p) => (
            <button key={p.id} className={state.activeProfile === p.id ? 'chip active' : 'chip'}
              onClick={() => setState((s) => ({ ...s, activeProfile: p.id }))}>{p.name}</button>
          ))}
        </div>
        <div className="hero-actions">
          <input value={profileName} onChange={(e) => setProfileName(e.target.value)} placeholder="Nome do novo perfil" />
          <button className="btn-ghost" onClick={() => {
            if (!profileName.trim()) return;
            setState((s) => ({ ...s, profiles: [...s.profiles, { id: uid(), name: profileName.trim(), color: '#FFC400' }] }));
            setProfileName('');
          }}>Adicionar perfil</button>
        </div>
      </section>

      <section id="cfg-dados">
        <h3>Dados</h3>
        <div className="hero-actions">
          <button className="btn-ghost" onClick={() => { setState((s) => ({ ...s, history: [] })); setToast('Histórico limpo.'); }}>Limpar histórico</button>
          <button className="btn-ghost" onClick={() => { setState((s) => ({ ...s, favorites: [] })); setToast('Favoritos limpos.'); }}>Limpar favoritos</button>
          <button className="btn-ghost danger" onClick={() => {
            localStorage.clear();
            setItems([]);
            setState((s) => ({ ...s, sources: [], favorites: [], history: [] }));
            setToast('Cache e dados locais limpos.');
          }}>Limpar cache e dados</button>
        </div>
        <p className="hint">Limpar cache e dados apaga contas salvas neste aparelho. Na próxima abertura o app volta pra tela de entrada.</p>
      </section>
    </div>
  );
}
