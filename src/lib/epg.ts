import { fetchText, withScheme } from './http';
import type { EpgProgram } from '../types';

function parseXmltvDate(v: string): number {
  // 20261224193000 +0000
  const m = v.match(/(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?\s*([+-]\d{4})?/);
  if (!m) return NaN;
  const [, y, mo, d, h, mi, s = '00', tz] = m;
  let t = Date.UTC(+y, +mo - 1, +d, +h, +mi, +s);
  if (tz) {
    const sign = tz[0] === '+' ? 1 : -1;
    t -= sign * (Number(tz.slice(1, 3)) * 60 + Number(tz.slice(3))) * 60000;
  }
  return t;
}

function decode(s: string): string {
  return s.replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1')
    .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"').replace(/&#39;|&apos;/g, "'").trim();
}

/** Parser XMLTV (EPG) sem dependência de DOM — testável em Node e no app. */
export function parseXmltv(xml: string): Map<string, EpgProgram[]> {
  const map = new Map<string, EpgProgram[]>();
  const re = /<programme\b([^>]*)>([\s\S]*?)<\/programme>/gi;
  let m: RegExpExecArray | null;
  while ((m = re.exec(xml))) {
    const attrs = m[1];
    const get = (k: string) => attrs.match(new RegExp(`${k}="([^"]*)"`))?.[1] ?? '';
    const channelId = get('channel');
    const start = parseXmltvDate(get('start'));
    const stop = parseXmltvDate(get('stop'));
    const title = decode(m[2].match(/<title[^>]*>([\s\S]*?)<\/title>/i)?.[1] ?? 'Sem título');
    const description = decode(m[2].match(/<desc[^>]*>([\s\S]*?)<\/desc>/i)?.[1] ?? '') || undefined;
    if (!channelId || Number.isNaN(start)) continue;
    const list = map.get(channelId) ?? [];
    list.push({ channelId, title, description, start, stop: Number.isNaN(stop) ? start + 3600000 : stop });
    map.set(channelId, list);
  }
  for (const list of map.values()) list.sort((a, b) => a.start - b.start);
  return map;
}

export function nowNext(programs: EpgProgram[] | undefined, at = Date.now()) {
  if (!programs?.length) return { now: undefined, next: undefined };
  const idx = programs.findIndex((p) => p.start <= at && at < p.stop);
  if (idx >= 0) return { now: programs[idx], next: programs[idx + 1] };
  const next = programs.find((p) => p.start > at);
  return { now: undefined, next };
}

export async function fetchEpg(url: string): Promise<Map<string, EpgProgram[]>> {
  const res = await fetchText(withScheme(url), 30000);
  if (!res.ok) throw new Error(`Falha ao baixar o EPG (HTTP ${res.status}).`);
  if (res.text.length > 45_000_000) throw new Error('EPG grande demais para o aparelho.');
  return parseXmltv(res.text);
}
