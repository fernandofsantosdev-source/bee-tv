import { describe, expect, it, vi } from 'vitest';
import { loadXtream, streamUrl, validateXtream } from '../src/lib/xtream';

const creds = { server: 'http://srv.exemplo:8080/', username: 'user', password: 'pass' };

function mockFetch(routes: Record<string, unknown>) {
  return vi.fn(async (url: string) => {
    const action = new URL(url).searchParams.get('action') ?? 'auth';
    return { ok: true, status: 200, json: async () => routes[action] ?? [] } as Response;
  }) as unknown as typeof fetch;
}

describe('Xtream', () => {
  it('monta URLs de stream sem vazar em logs', () => {
    expect(streamUrl(creds, 'live', 10)).toBe('http://srv.exemplo:8080/live/user/pass/10.m3u8');
    expect(streamUrl(creds, 'movie', 5, 'mkv')).toBe('http://srv.exemplo:8080/movie/user/pass/5.mkv');
  });
  it('valida conexão e rejeita login inválido', async () => {
    const ok = mockFetch({ auth: { user_info: { auth: 1, status: 'Active' } } });
    await expect(validateXtream(creds, ok)).resolves.toMatchObject({ status: 'Active' });
    const bad = mockFetch({ auth: { user_info: { auth: 0 } } });
    await expect(validateXtream(creds, bad)).rejects.toThrow(/inválidos/);
  });
  it('carrega categorias, canais, filmes e séries', async () => {
    const fetchFn = mockFetch({
      auth: { user_info: { auth: 1, status: 'Active' } },
      get_live_categories: [{ category_id: '1', category_name: 'Esportes' }],
      get_vod_categories: [], get_series_categories: [],
      get_live_streams: [{ stream_id: 10, name: 'Canal Esporte', category_id: '1', epg_channel_id: 'esp.br' }],
      get_vod_streams: [{ stream_id: 5, name: 'Filme X', category_id: '9', container_extension: 'mp4' }],
      get_series: [{ series_id: 7, name: 'Série Y', category_id: '9', plot: 'Sinopse' }],
    });
    const items = await loadXtream(creds, 'xt', fetchFn);
    expect(items.map((i) => i.kind)).toEqual(['live', 'movie', 'series']);
    expect(items[0].category).toBe('Esportes');
    expect(items[0].tvgId).toBe('esp.br');
  });
});

import { normalizeServer } from '../src/lib/xtream';
describe('normalizeServer', () => {
  it('aceita host:porta sem esquema (FastoCloud/EZServer/Xtream)', () => {
    expect(normalizeServer('painel.exemplo:8080/')).toBe('http://painel.exemplo:8080');
    expect(normalizeServer('https://painel.exemplo')).toBe('https://painel.exemplo');
  });
});
