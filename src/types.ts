export type ContentKind = 'live' | 'movie' | 'series' | 'episode';

export interface ContentItem {
  id: string;
  kind: ContentKind;
  name: string;
  url: string;
  logo?: string;
  category: string;
  tvgId?: string;
  description?: string;
  year?: string;
  rating?: string;
  duration?: string;
  sourceId: string;
  seriesId?: string;
  season?: number;
  episode?: number;
  containerExtension?: string;
  norm?: string; // nome normalizado (cache p/ nao recalcular 34k itens)
  qs?: number;   // pontuacao de qualidade (cache)
}

export interface Source {
  id: string;
  name: string;
  type: 'm3u-url' | 'm3u-file' | 'xtream' | 'fastocloud' | 'ezserver' | 'demo';
  url?: string;
  username?: string;
  /** Senha guardada apenas no aparelho (localStorage do app). Nunca enviada a terceiros além do servidor Xtream informado. */
  password?: string;
  epgUrl?: string;
  addedAt: number;
}

export interface EpgProgram {
  channelId: string;
  title: string;
  description?: string;
  start: number;
  stop: number;
}

export interface HistoryEntry {
  itemId: string;
  name: string;
  logo?: string;
  url: string;
  kind: ContentKind;
  category: string;
  sourceId: string;
  position: number;
  duration: number;
  updatedAt: number;
}

export interface Profile { id: string; name: string; color: string; }

/** Painéis que usam a mesma API do Xtream Codes (player_api.php). */
export const isXtreamLike = (t: Source['type']) => t === 'xtream' || t === 'fastocloud' || t === 'ezserver';
export const SOURCE_LABELS: Record<Source['type'], string> = {
  'm3u-url': 'M3U', 'm3u-file': 'Arquivo M3U', xtream: 'Xtream Codes',
  fastocloud: 'FastoCloud', ezserver: 'EZServer', demo: 'Demonstração',
};
