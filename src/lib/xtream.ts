import type { ContentItem } from '../types';
import { fetchText } from './http';

export interface XtreamCreds { server: string; username: string; password: string; }

export function normalizeServer(server: string): string {
  let s = server.trim();
  // Aceita colar a URL completa do painel/lista: tira player_api.php, get.php e a query.
  s = s.replace(/\/(player_api|get|xmltv)\.php.*$/i, '').replace(/\?.*$/, '').replace(/\/+$/, '');
  // Painéis (Xtream/FastoCloud/EZServer) costumam ser passados só como host:porta.
  return /^https?:\/\//i.test(s) ? s : `http://${s}`;
}

/** Endereços pra tentar, na ordem: o informado, http<->https e portas comuns de painel. */
export function serverCandidates(server: string): string[] {
  const base = normalizeServer(server);
  const out = [base];
  try {
    const u = new URL(base);
    const flipped = new URL(base);
    flipped.protocol = u.protocol === 'https:' ? 'http:' : 'https:';
    out.push(flipped.toString().replace(/\/+$/, ''));
    if (!u.port) {
      for (const port of ['8080', '8880', '25461']) {
        const c = new URL(base); c.protocol = 'http:'; c.port = port;
        out.push(c.toString().replace(/\/+$/, ''));
      }
    }
  } catch { /* mantém só o informado */ }
  return [...new Set(out)];
}

export function apiUrl(c: XtreamCreds, action?: string, extra: Record<string, string> = {}): string {
  const u = new URL(`${normalizeServer(c.server)}/player_api.php`);
  u.searchParams.set('username', c.username.trim());
  u.searchParams.set('password', c.password.trim());
  if (action) u.searchParams.set('action', action);
  for (const [k, v] of Object.entries(extra)) u.searchParams.set(k, v);
  return u.toString();
}

export function streamUrl(c: XtreamCreds, kind: 'live' | 'movie' | 'series', id: string | number, ext = 'm3u8'): string {
  const base = normalizeServer(c.server);
  const u = encodeURIComponent(c.username.trim());
  const p = encodeURIComponent(c.password.trim());
  if (kind === 'live') return `${base}/live/${u}/${p}/${id}.${ext}`;
  if (kind === 'movie') return `${base}/movie/${u}/${p}/${id}.${ext}`;
  return `${base}/series/${u}/${p}/${id}.${ext}`;
}

async function getJson(url: string, fetchFn?: typeof fetch, timeoutMs = 20000): Promise<any> {
  let status: number; let text: string;
  if (fetchFn) {
    const res = await fetchFn(url);
    status = res.status;
    text = typeof res.text === 'function' ? await res.text() : JSON.stringify(await res.json());
    if (!res.ok) throw new Error(`O servidor respondeu HTTP ${status}. Confira o endereço e a porta.`);
  } else {
    const res = await fetchText(url, timeoutMs);
    status = res.status; text = res.text;
    if (!res.ok) throw new Error(`O servidor respondeu HTTP ${status}. Confira o endereço e a porta.`);
  }
  try {
    return JSON.parse(text);
  } catch {
    throw new Error('O servidor respondeu, mas não parece um painel Xtream/FastoCloud/EZServer válido nesse endereço/porta.');
  }
}

export async function validateXtream(c: XtreamCreds, fetchFn?: typeof fetch) {
  let lastError: Error | null = null;
  for (const server of serverCandidates(c.server)) {
    try {
      const data = await getJson(apiUrl({ ...c, server }), fetchFn);
      const auth = data?.user_info?.auth;
      if (auth !== 1 && auth !== '1' && auth !== true) {
        throw new Error('Usuário ou senha inválidos. Confira os dados da conta (sem espaços).');
      }
      return {
        server,
        status: (data.user_info.status as string) ?? 'Active',
        expDate: data.user_info.exp_date ? new Date(Number(data.user_info.exp_date) * 1000) : null,
        maxConnections: data.user_info.max_connections as string,
      };
    } catch (e: any) {
      // Senha errada não adianta tentar outra porta.
      if (/Usuário ou senha inválidos/.test(e?.message ?? '')) throw e;
      lastError = e;
    }
  }
  throw lastError ?? new Error('Não consegui conectar no servidor. Confira o endereço e a porta.');
}

interface Cat { category_id: string; category_name: string; }
async function categories(c: XtreamCreds, action: string, fetchFn?: typeof fetch): Promise<Map<string, string>> {
  const list: Cat[] = await getJson(apiUrl(c, action), fetchFn).catch(() => []);
  return new Map((Array.isArray(list) ? list : []).map((x) => [String(x.category_id), x.category_name]));
}

export type CatalogStage = 'live' | 'vod' | 'series';
export async function loadXtream(cIn: XtreamCreds, sourceId: string, fetchFn?: typeof fetch,
  onStage?: (stage: CatalogStage, count: number) => void): Promise<ContentItem[]> {
  const info = await validateXtream(cIn, fetchFn);
  const c = { ...cIn, server: info.server };
  const [liveCats, vodCats, seriesCats] = await Promise.all([
    categories(c, 'get_live_categories', fetchFn),
    categories(c, 'get_vod_categories', fetchFn),
    categories(c, 'get_series_categories', fetchFn),
  ]);
  // Catálogos de filmes/séries são JSONs gigantes: baixar um de cada vez,
  // com timeout longo e nova tentativa. Em paralelo com timeout curto,
  // filmes e séries estouravam o tempo e sumiam em silêncio.
  async function catalog(action: string): Promise<any[]> {
    for (let attempt = 0; attempt < 3; attempt++) {
      try {
        const data = await getJson(apiUrl(c, action), fetchFn, 120000);
        if (Array.isArray(data) && data.length) return data;
        if (Array.isArray(data) && attempt === 2) return data;
      } catch { /* tenta de novo */ }
      await new Promise((r) => setTimeout(r, 800 * (attempt + 1)));
    }
    return [];
  }
  const live = await catalog('get_live_streams'); onStage?.('live', live.length);
  const vod = await catalog('get_vod_streams'); onStage?.('vod', vod.length);
  const series = await catalog('get_series'); onStage?.('series', series.length);
  const items: ContentItem[] = [];
  for (const s of Array.isArray(live) ? live : []) {
    items.push({
      id: `${sourceId}:live:${s.stream_id}`, kind: 'live', name: s.name,
      url: streamUrl(c, 'live', s.stream_id, 'm3u8'), logo: s.stream_icon || undefined,
      category: liveCats.get(String(s.category_id)) || 'TV ao vivo',
      tvgId: s.epg_channel_id || undefined, sourceId,
    });
  }
  for (const s of Array.isArray(vod) ? vod : []) {
    const ext = s.container_extension || 'mp4';
    items.push({
      id: `${sourceId}:movie:${s.stream_id}`, kind: 'movie', name: s.name,
      url: streamUrl(c, 'movie', s.stream_id, ext), logo: s.stream_icon || undefined,
      category: vodCats.get(String(s.category_id)) || 'Filmes',
      rating: s.rating ? String(s.rating) : undefined, sourceId, containerExtension: ext,
    });
  }
  for (const s of Array.isArray(series) ? series : []) {
    items.push({
      id: `${sourceId}:series:${s.series_id}`, kind: 'series', name: s.name, url: '',
      logo: s.cover || undefined, category: seriesCats.get(String(s.category_id)) || 'Séries',
      description: s.plot || undefined, year: s.releaseDate?.slice(0, 4), rating: s.rating ? String(s.rating) : undefined,
      sourceId, seriesId: String(s.series_id),
    });
  }
  if (!items.length) throw new Error('Conexão válida, mas nenhum conteúdo foi retornado pelo servidor.');
  return items;
}

export async function loadSeriesEpisodes(c: XtreamCreds, series: ContentItem, fetchFn?: typeof fetch): Promise<ContentItem[]> {
  const data = await getJson(apiUrl(c, 'get_series_info', { series_id: series.seriesId! }), fetchFn);
  const episodes: ContentItem[] = [];
  const seasons = data?.episodes ?? {};
  for (const [seasonKey, list] of Object.entries<any>(seasons)) {
    for (const ep of Array.isArray(list) ? list : []) {
      const ext = ep.container_extension || 'mp4';
      episodes.push({
        id: `${series.sourceId}:ep:${ep.id}`, kind: 'episode',
        name: ep.title || `Episódio ${ep.episode_num}`,
        url: streamUrl(c, 'series', ep.id, ext),
        logo: ep.info?.movie_image || series.logo,
        category: series.category, description: ep.info?.plot || undefined,
        duration: ep.info?.duration || undefined,
        season: Number(seasonKey), episode: Number(ep.episode_num),
        sourceId: series.sourceId, seriesId: series.seriesId, containerExtension: ext,
      });
    }
  }
  return episodes.sort((a, b) => (a.season! - b.season!) || (a.episode! - b.episode!));
}

export async function loadVodInfo(c: XtreamCreds, item: ContentItem, fetchFn?: typeof fetch) {
  const vodId = item.id.split(':').pop()!;
  const data = await getJson(apiUrl(c, 'get_vod_info', { vod_id: vodId }), fetchFn);
  return {
    description: data?.info?.plot as string | undefined,
    year: (data?.info?.releasedate as string | undefined)?.slice(0, 4),
    duration: data?.info?.duration as string | undefined,
    logo: (data?.info?.movie_image as string | undefined) || item.logo,
  };
}
