/** GET com timeout e mensagem clara. No Android, o CapacitorHttp (ativado no
 * capacitor.config) intercepta o fetch e faz a requisição nativa, sem o
 * bloqueio de CORS que os painéis IPTV costumam ter no navegador/WebView. */
export async function fetchText(url: string, timeoutMs = 20000): Promise<{ ok: boolean; status: number; text: string }> {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(url, { signal: ctrl.signal, redirect: 'follow' });
    return { ok: res.ok, status: res.status, text: await res.text() };
  } catch (e: any) {
    if (e?.name === 'AbortError') {
      throw new Error('O servidor demorou demais pra responder. Confira o endereço/porta e tente de novo.');
    }
    throw new Error('Não consegui conectar no servidor. Confira o endereço, a porta e tua internet.');
  } finally {
    clearTimeout(timer);
  }
}

export function withScheme(url: string): string {
  const u = url.trim();
  return /^(https?|data|blob):/i.test(u) ? u : `http://${u}`;
}
