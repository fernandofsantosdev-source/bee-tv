import type { ContentItem } from '../types';

/** Nome comparável: sem acento, sem qualidade (4K/HD/FHD), sem número do canal. */
export function normalizeName(name: string): string {
  return name
    .normalize('NFD').replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/\[[^\]]*\]|\([^)]*\)/g, ' ')
    .replace(/^\s*\d+\s*[-.:|]?\s*/, ' ')
    .replace(/\b(4k|uhd|2160p|fhd|full\s*hd|1080p|hd|720p|sd|480p|hevc|h\.?265|x265|h\.?264|x264)\b/g, ' ')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim().replace(/\s+/g, ' ');
}

function qualityScore(item: ContentItem): number {
  const n = item.name.toLowerCase();
  const is4k = /\b(4k|uhd|2160p)\b/.test(n);
  const isFhd = /\b(fhd|full\s*hd|1080p)\b/.test(n);
  const isHd = /\b(hd|720p)\b/.test(n);
  const isSd = /\b(sd|480p)\b/.test(n);
  // Ao vivo: FHD/HD abrem em qualquer aparelho; 4K costuma travar/não decodificar.
  // Filme/série: maior qualidade vence.
  if (item.kind === 'live') return isFhd ? 40 : isHd ? 34 : is4k ? 22 : isSd ? 10 : 16;
  return is4k ? 40 : isFhd ? 34 : isHd ? 26 : isSd ? 10 : 16;
}

function score(item: ContentItem, preferred: Set<string>): number {
  if (item.qs == null) item.qs = qualityScore(item);
  return item.qs
    + (item.logo ? 6 : 0)
    + (item.description ? 3 : 0)
    + Math.min(Number(item.rating) || 0, 10)
    + (preferred.has(item.id) ? 100 : 0); // favorito/histórico nunca some
}

/**
 * Junta o conteúdo de todas as listas/contas removendo repetidos.
 * Mesmo canal/filme/série em duas listas aparece uma vez só,
 * ficando a melhor cópia (qualidade que abre, com capa e nota).
 */
export function dedupeItems(items: ContentItem[], preferredIds: string[] = []): ContentItem[] {
  const preferred = new Set(preferredIds);
  const best = new Map<string, { item: ContentItem; score: number; order: number }>();
  items.forEach((item, order) => {
    const year = item.year ?? item.name.match(/\((19|20)\d{2}\)/)?.[0].replace(/\D/g, '') ?? '';
    if (!item.norm) item.norm = normalizeName(item.name);
    const normalized = item.norm;
    // Nome que some na normalização nunca junta com outro (senão some conteúdo).
    const key = normalized.length >= 3
      ? `${item.kind}|${normalized}|${item.kind === 'live' ? '' : year}`
      : `${item.kind}|id:${item.id}`;
    const s = score(item, preferred);
    const current = best.get(key);
    if (!current) best.set(key, { item, score: s, order });
    else if (s > current.score) best.set(key, { item, score: s, order: current.order });
  });
  return [...best.values()].sort((a, b) => a.order - b.order).map((x) => x.item);
}
