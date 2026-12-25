import { describe, expect, it } from 'vitest';
import { defaultState, loadState, saveState, toggleFavorite, upsertHistory } from '../src/lib/store';

describe('store', () => {
  it('persiste e recarrega favoritos', () => {
    const mem = new Map<string, string>();
    const storage = { getItem: (k: string) => mem.get(k) ?? null, setItem: (k: string, v: string) => { mem.set(k, v); } };
    let s = toggleFavorite(structuredClone(defaultState), 'item1');
    saveState(s, storage);
    s = loadState(storage);
    expect(s.favorites).toContain('item1');
    s = toggleFavorite(s, 'item1');
    expect(s.favorites).not.toContain('item1');
  });
  it('histórico mantém item único e mais recente primeiro', () => {
    const entry = { itemId: 'a', name: 'A', url: 'u', kind: 'movie' as const, category: 'Filmes', sourceId: 's', position: 10, duration: 100, updatedAt: 1 };
    let s = upsertHistory(structuredClone(defaultState), entry);
    s = upsertHistory(s, { ...entry, position: 50, updatedAt: 2 });
    expect(s.history).toHaveLength(1);
    expect(s.history[0].position).toBe(50);
  });
  it('estado corrompido volta ao padrão', () => {
    const s = loadState({ getItem: () => '{quebrado' });
    expect(s.profiles.length).toBeGreaterThan(0);
  });
});

import { defaultImage } from '../src/lib/store';
describe('ajustes de imagem', () => {
  it('estado antigo sem imagem ganha o padrão', () => {
    const old = JSON.stringify({ sources: [], favorites: [], history: [], profiles: [], activeProfile: 'p1',
      settings: { autoplayNext: true, buffer: 'normal', theme: 'dark', language: 'pt-BR' } });
    const state = loadState({ getItem: () => old });
    expect(state.settings.image).toEqual(defaultImage);
  });
  it('preserva ajustes de imagem salvos', () => {
    const saved = JSON.stringify({ settings: { image: { preset: 'vivo', brightness: 105, contrast: 112, saturation: 128, sharpness: 35 } } });
    const state = loadState({ getItem: () => saved });
    expect(state.settings.image.preset).toBe('vivo');
    expect(state.settings.image.sharpness).toBe(35);
    expect(state.settings.buffer).toBe('normal');
  });
});
