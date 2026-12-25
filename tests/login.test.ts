import { createServer, type Server } from 'node:http';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { loadXtream, normalizeServer, serverCandidates, validateXtream } from '../src/lib/xtream';
import { fetchM3U } from '../src/lib/m3u';

// Painel Xtream/FastoCloud/EZServer simulado, SEM header de CORS (igual painel real).
let server: Server; let base = '';
beforeAll(async () => {
  server = createServer((req, res) => {
    const u = new URL(req.url ?? '/', 'http://x');
    if (u.pathname === '/lista.m3u') {
      res.end('#EXTM3U\n#EXTINF:-1 group-title="Esportes",Canal Teste\nhttp://x/canal.m3u8\n');
      return;
    }
    if (u.pathname !== '/player_api.php') { res.statusCode = 404; res.end('not found'); return; }
    const user = u.searchParams.get('username'); const pass = u.searchParams.get('password');
    const action = u.searchParams.get('action');
    const json = (o: unknown) => { res.setHeader('content-type', 'application/json'); res.end(JSON.stringify(o)); };
    if (user !== 'fernando' || pass !== '1234') return json({ user_info: { auth: 0 } });
    if (!action) return json({ user_info: { auth: 1, status: 'Active', exp_date: '1893456000', max_connections: '2' } });
    if (action === 'get_live_categories') return json([{ category_id: '1', category_name: 'Esportes' }]);
    if (action === 'get_live_streams') return json([{ stream_id: 10, name: 'Canal Teste', category_id: '1', epg_channel_id: 'teste.br' }]);
    if (action === 'get_vod_streams') return json([{ stream_id: 5, name: 'Filme Teste', category_id: '1', container_extension: 'mp4' }]);
    if (action === 'get_series') return json([{ series_id: 7, name: 'Série Teste', category_id: '1' }]);
    return json([]);
  });
  await new Promise<void>((r) => server.listen(0, '127.0.0.1', r));
  const addr = server.address() as { port: number };
  base = `127.0.0.1:${addr.port}`;
});
afterAll(() => server.close());

describe('login nos painéis (servidor real simulado)', () => {
  it('entra com host:porta sem http e carrega conteúdo', async () => {
    const info = await validateXtream({ server: base, username: 'fernando', password: '1234' });
    expect(info.status).toBe('Active');
    expect(info.server).toBe(`http://${base}`);
    const items = await loadXtream({ server: base, username: 'fernando', password: '1234' }, 'src1');
    expect(items.map((i) => i.kind)).toEqual(['live', 'movie', 'series']);
    expect(items[0].url).toContain('/live/fernando/1234/10.m3u8');
  });
  it('aceita colar a URL completa do player_api.php', async () => {
    const info = await validateXtream({ server: `http://${base}/player_api.php?username=x&password=y`, username: 'fernando', password: '1234' });
    expect(info.server).toBe(`http://${base}`);
  });
  it('senha errada dá erro claro e não tenta porta errada pra sempre', async () => {
    await expect(validateXtream({ server: base, username: 'fernando', password: 'errada' }))
      .rejects.toThrow(/Usuário ou senha inválidos/);
  });
  it('M3U por URL sem http também entra', async () => {
    const items = await fetchM3U(`${base}/lista.m3u`, 'm1');
    expect(items).toHaveLength(1);
    expect(items[0].name).toBe('Canal Teste');
  });
  it('candidatos incluem troca de esquema e portas comuns', () => {
    expect(serverCandidates('painel.exemplo')).toContain('http://painel.exemplo:8080');
    expect(normalizeServer('painel.exemplo:8880/get.php?username=a')).toBe('http://painel.exemplo:8880');
  });
});
