import { describe, expect, it } from 'vitest';
import { dedupeItems, normalizeName } from '../src/lib/dedupe';
import type { ContentItem } from '../src/types';

const item = (p: Partial<ContentItem>): ContentItem => ({
  id: Math.random().toString(), kind: 'live', name: 'Canal', url: 'http://x/1', category: 'TV', sourceId: 'a', ...p,
});

describe('juntar listas sem repetir', () => {
  it('normaliza nome tirando qualidade, acento e número', () => {
    expect(normalizeName('001 - CARTOON NETWORK 4K')).toBe('cartoon network');
    expect(normalizeName('Globo São Paulo HD')).toBe('globo sao paulo');
  });
  it('mesmo canal em duas listas aparece uma vez, fica o FHD que abre', () => {
    const out = dedupeItems([
      item({ id: '1', name: 'CARTOON NETWORK 4K', sourceId: 'lista1' }),
      item({ id: '2', name: 'Cartoon Network FHD', sourceId: 'lista2' }),
      item({ id: '3', name: 'Globo HD', sourceId: 'lista1' }),
    ]);
    expect(out.map((i) => i.id)).toEqual(['2', '3']);
  });
  it('filme repetido fica o de maior qualidade; ano diferente não junta', () => {
    const out = dedupeItems([
      item({ id: '1', kind: 'movie', name: 'Duna HD', year: '2021' }),
      item({ id: '2', kind: 'movie', name: 'Duna 4K', year: '2021' }),
      item({ id: '3', kind: 'movie', name: 'Duna', year: '1984' }),
    ]);
    expect(out.map((i) => i.id)).toEqual(['2', '3']);
  });
  it('cópia favoritada nunca some', () => {
    const out = dedupeItems([
      item({ id: 'fav', name: 'Globo SD' }),
      item({ id: 'outra', name: 'Globo FHD' }),
    ], ['fav']);
    expect(out.map((i) => i.id)).toEqual(['fav']);
  });
});

describe('proteção contra sumir conteúdo', () => {
  it('nome só com qualidade/ano não junta com outro', () => {
    const out = dedupeItems([
      item({ id: '1', kind: 'movie', name: '(2024) 4K' }),
      item({ id: '2', kind: 'movie', name: '(2023) HD' }),
      item({ id: '3', kind: 'series', name: '[HD]' }),
    ]);
    expect(out).toHaveLength(3);
  });
});
