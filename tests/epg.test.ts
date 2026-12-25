import { describe, expect, it } from 'vitest';
import { nowNext, parseXmltv } from '../src/lib/epg';

const xml = `<?xml version="1.0"?><tv>
<programme start="20261224190000 +0000" stop="20261224200000 +0000" channel="globo.br">
<title>Jornal da Noite</title><desc>Notícias do dia</desc></programme>
<programme start="20261224200000 +0000" stop="20261224210000 +0000" channel="globo.br">
<title>Novela</title></programme></tv>`;

describe('parseXmltv', () => {
  it('lê programas com horários e descrição', () => {
    const guide = parseXmltv(xml);
    const list = guide.get('globo.br')!;
    expect(list).toHaveLength(2);
    expect(list[0].title).toBe('Jornal da Noite');
    expect(list[0].description).toBe('Notícias do dia');
  });
  it('identifica programa atual e próximo', () => {
    const list = parseXmltv(xml).get('globo.br')!;
    const { now, next } = nowNext(list, Date.UTC(2026, 11, 24, 19, 30));
    expect(now?.title).toBe('Jornal da Noite');
    expect(next?.title).toBe('Novela');
  });
});
