import { describe, expect, it } from 'vitest';
import { parseM3U } from '../src/lib/m3u';

const sample = `#EXTM3U
#EXTINF:-1 tvg-id="globo.br" tvg-logo="https://img/logo.png" group-title="Abertos",Canal Exemplo
https://servidor/stream.m3u8
#EXTINF:-1 group-title="Filmes",Um Filme Qualquer
https://servidor/filme.mp4
#EXTINF:-1 group-title="Séries",Minha Série S01E02
https://servidor/ep.mp4`;

describe('parseM3U', () => {
  it('lê EXTINF, logo, tvg-id, categoria e URL', () => {
    const items = parseM3U(sample, 'src1');
    expect(items).toHaveLength(3);
    expect(items[0]).toMatchObject({ name: 'Canal Exemplo', tvgId: 'globo.br', category: 'Abertos', kind: 'live' });
    expect(items[0].logo).toContain('logo.png');
  });
  it('classifica filmes e séries', () => {
    const items = parseM3U(sample, 'src1');
    expect(items[1].kind).toBe('movie');
    expect(items[2].kind).toBe('series');
  });
  it('rejeita arquivo inválido', () => {
    expect(() => parseM3U('isto não é m3u', 'x')).toThrow(/inválido/);
    expect(() => parseM3U('#EXTM3U\n#EXTINF:-1,Sem URL', 'x')).toThrow(/Nenhum canal/);
  });
});
