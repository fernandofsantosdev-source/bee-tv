import type { ContentItem } from '../types';
import { fetchText, withScheme } from './http';

function attr(line: string, key: string): string | undefined {
  const m = line.match(new RegExp(`${key}="([^"]*)"`, 'i'));
  return m?.[1]?.trim() || undefined;
}

export function classify(name: string, group: string, url: string): ContentItem['kind'] {
  const g = `${group} ${name}`.toLowerCase();
  if (/\b(filmes?|movies?|vod|cinema)\b/.test(g)) return 'movie';
  if (/\b(s[ée]ries?|series|temporada|season)\b/.test(g) || /s\d{1,2}\s*e\d{1,3}/i.test(name)) return 'series';
  if (/\.(mp4|mkv|avi|mov)(\?|$)/i.test(url)) return 'movie';
  return 'live';
}

/** Parser M3U/M3U8 com EXTINF, tvg-id, tvg-logo e group-title. */
export function parseM3U(text: string, sourceId: string): ContentItem[] {
  if (!text || !/#EXTM3U|#EXTINF/i.test(text)) {
    throw new Error('Arquivo inválido: não parece uma lista M3U (faltam #EXTM3U/#EXTINF).');
  }
  const lines = text.split(/\r?\n/);
  const items: ContentItem[] = [];
  let pending: Partial<ContentItem> | null = null;
  for (const raw of lines) {
    const line = raw.trim();
    if (!line) continue;
    if (line.startsWith('#EXTINF')) {
      const comma = line.lastIndexOf(',');
      const name = comma >= 0 ? line.slice(comma + 1).trim() : 'Sem nome';
      const category = attr(line, 'group-title') || 'Sem categoria';
      pending = {
        name: name || 'Sem nome',
        logo: attr(line, 'tvg-logo'),
        tvgId: attr(line, 'tvg-id'),
        category,
      };
    } else if (line.startsWith('#')) {
      continue;
    } else if (/^(https?|rtmp|rtsp):\/\//i.test(line)) {
      const base = pending ?? { name: `Canal ${items.length + 1}`, category: 'Sem categoria' };
      const kind = classify(base.name!, base.category!, line);
      items.push({
        id: `${sourceId}:${items.length}:${base.name}`,
        kind,
        name: base.name!,
        url: line,
        logo: base.logo,
        tvgId: base.tvgId,
        category: base.category!,
        sourceId,
      });
      pending = null;
    }
  }
  if (!items.length) throw new Error('Nenhum canal válido encontrado na lista M3U.');
  return items;
}

export async function fetchM3U(url: string, sourceId: string): Promise<ContentItem[]> {
  const res = await fetchText(withScheme(url), 30000);
  if (!res.ok) throw new Error(`Falha ao baixar a lista (HTTP ${res.status}). Confira a URL.`);
  if (!res.text.includes('#EXTM3U') && !res.text.includes('#EXTINF')) {
    throw new Error('Esse endereço não retornou uma lista M3U válida. Confira a URL (usuário/senha/porta).');
  }
  return parseM3U(res.text, sourceId);
}
