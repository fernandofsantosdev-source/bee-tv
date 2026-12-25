/**
 * Busca automatica de legenda em portugues pelo titulo.
 * 1) OpenSubtitles REST, se a pessoa colar a chave gratis dela.
 * 2) OpenSubtitles classico (XML-RPC anonimo) como tentativa sem chave.
 * Nenhum dos dois e garantido: servico fora do ar ou titulo sem legenda
 * em pt retorna vazio e a tela oferece carregar arquivo/link.
 */

export function cleanTitle(name: string): { query: string; year?: string; season?: number; episode?: number } {
  let s = name.replace(/\[[^\]]*\]|\([^)]*\)/g, ' ');
  const ep = s.match(/S(\d{1,2})\s*E(\d{1,3})/i);
  const year = s.match(/\b(19|20)\d{2}\b/)?.[0];
  s = s
    .replace(/\b(4K|UHD|FHD|HD|SD|HEVC|H\.?265|H\.?264|X264|X265|WEB-?DL|WEBRIP|BLURAY|BDRIP|HDRIP|DVDRIP|CAM|DUAL|DUBLADO|LEGENDADO|NACIONAL|COMPLETO|1080P|720P|480P|2160P)\b/gi, ' ')
    .replace(/S\d{1,2}\s*E\d{1,3}/gi, ' ')
    .replace(/\b(19|20)\d{2}\b/g, ' ')
    .replace(/[._|]+/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
  return {
    query: s,
    year,
    season: ep ? Number(ep[1]) : undefined,
    episode: ep ? Number(ep[2]) : undefined,
  };
}

async function gunzipToText(buf: ArrayBuffer): Promise<string> {
  const DS = (globalThis as any).DecompressionStream;
  if (DS) {
    const stream = new Blob([buf]).stream().pipeThrough(new DS('gzip'));
    return await new Response(stream).text();
  }
  return new TextDecoder('utf-8', { fatal: false }).decode(buf);
}

async function fetchBuf(url: string, headers: Record<string, string> = {}): Promise<ArrayBuffer> {
  const cap = (window as any).Capacitor;
  if (cap?.Plugins?.CapacitorHttp) {
    const r = await cap.Plugins.CapacitorHttp.get({
      url, headers, responseType: 'arraybuffer', connectTimeout: 20000, readTimeout: 30000,
    });
    if (r.status < 200 || r.status >= 300) throw new Error(`HTTP ${r.status}`);
    // CapacitorHttp devolve base64 quando responseType=arraybuffer
    const bin = atob(typeof r.data === 'string' ? r.data : '');
    const bytes = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    return bytes.buffer;
  }
  const r = await fetch(url, { headers });
  if (!r.ok) throw new Error(`HTTP ${r.status}`);
  return await r.arrayBuffer();
}

async function fetchJson(url: string, headers: Record<string, string> = {}): Promise<any> {
  const buf = await fetchBuf(url, headers);
  return JSON.parse(new TextDecoder().decode(buf));
}

/** Com chave gratis do opensubtitles.com (Configuracoes da conta deles). */
async function searchWithKey(name: string, apiKey: string): Promise<string | null> {
  const { query, year, season, episode } = cleanTitle(name);
  const params = new URLSearchParams({ query, languages: 'pt-br,pt' });
  if (year && !season) params.set('year', year);
  if (season) params.set('season_number', String(season));
  if (episode) params.set('episode_number', String(episode));
  const headers = { 'Api-Key': apiKey, 'Content-Type': 'application/json', 'User-Agent': 'BUMBLEE BEE TV v5' };
  const found = await fetchJson(`https://api.opensubtitles.com/api/v1/subtitles?${params}`, headers);
  const first = found?.data?.find((d: any) => d?.attributes?.files?.length);
  const fileId = first?.attributes?.files?.[0]?.file_id;
  if (!fileId) return null;
  const cap = (window as any).Capacitor;
  let link: string | undefined;
  if (cap?.Plugins?.CapacitorHttp) {
    const r = await cap.Plugins.CapacitorHttp.post({
      url: 'https://api.opensubtitles.com/api/v1/download',
      headers, data: { file_id: fileId }, connectTimeout: 20000, readTimeout: 30000,
    });
    link = (typeof r.data === 'string' ? JSON.parse(r.data) : r.data)?.link;
  } else {
    const r = await fetch('https://api.opensubtitles.com/api/v1/download', {
      method: 'POST', headers, body: JSON.stringify({ file_id: fileId }),
    });
    link = (await r.json())?.link;
  }
  if (!link) return null;
  const buf = await fetchBuf(link);
  const head = new Uint8Array(buf.slice(0, 2));
  return head[0] === 0x1f && head[1] === 0x8b
    ? gunzipToText(buf)
    : new TextDecoder('utf-8', { fatal: false }).decode(buf);
}

/** Tentativa sem chave pelo servico classico. Pode estar bloqueado. */
async function searchClassic(name: string): Promise<string | null> {
  const { query, season, episode } = cleanTitle(name);
  const rpc = async (method: string, params: string) => {
    const body = `<?xml version="1.0"?><methodCall><methodName>${method}</methodName><params>${params}</params></methodCall>`;
    const cap = (window as any).Capacitor;
    let text: string;
    if (cap?.Plugins?.CapacitorHttp) {
      const r = await cap.Plugins.CapacitorHttp.post({
        url: 'https://api.opensubtitles.org/xml-rpc',
        headers: { 'Content-Type': 'text/xml', 'User-Agent': 'TemporaryUserAgent' },
        data: body, connectTimeout: 20000, readTimeout: 30000,
      });
      text = typeof r.data === 'string' ? r.data : JSON.stringify(r.data);
    } else {
      const r = await fetch('https://api.opensubtitles.org/xml-rpc', {
        method: 'POST',
        headers: { 'Content-Type': 'text/xml' },
        body,
      });
      text = await r.text();
    }
    return text;
  };
  const esc = (t: string) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  const login = await rpc('LogIn',
    '<param><value><string></string></value></param>'
    + '<param><value><string></string></value></param>'
    + '<param><value><string>pt</string></value></param>'
    + '<param><value><string>TemporaryUserAgent</string></value></param>');
  const token = login.match(/<name>token<\/name>\s*<value><string>([^<]+)<\/string>/)?.[1];
  if (!token) return null;
  const searchParams = '<param><value><string>' + esc(token) + '</string></value></param>'
    + '<param><value><array><data><value><struct>'
    + '<member><name>sublanguageid</name><value><string>pob</string></value></member>'
    + `<member><name>query</name><value><string>${esc(query)}</string></value></member>`
    + (season ? `<member><name>season</name><value><string>${season}</string></value></member>` : '')
    + (episode ? `<member><name>episode</name><value><string>${episode}</string></value></member>` : '')
    + '</struct></value></data></array></value></param>';
  const found = await rpc('SearchSubtitles', searchParams);
  const link = found.match(/<name>SubDownloadLink<\/name>\s*<value><string>([^<]+)<\/string>/)?.[1]
    ?.replace(/&amp;/g, '&');
  if (!link) return null;
  const buf = await fetchBuf(link);
  return gunzipToText(buf);
}

export async function searchSubtitle(name: string, apiKey: string): Promise<string | null> {
  if (apiKey.trim()) {
    try {
      const withKey = await searchWithKey(name, apiKey.trim());
      if (withKey) return withKey;
    } catch { /* cai pra tentativa sem chave */ }
  }
  try {
    return await searchClassic(name);
  } catch {
    return null;
  }
}
