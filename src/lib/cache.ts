import type { ContentItem } from '../types';

/**
 * Cache do catalogo no aparelho (IndexedDB): na abertura o app mostra
 * o conteudo salvo na hora e atualiza por tras, sem esperar o painel.
 */
const DB = 'bee-tv-cache';
const STORE = 'catalogs';

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB, 1);
    req.onupgradeneeded = () => { req.result.createObjectStore(STORE); };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export interface CachedCatalog { items: ContentItem[]; savedAt: number }

export async function cacheGet(sourceId: string): Promise<CachedCatalog | null> {
  try {
    const db = await openDb();
    return await new Promise((resolve) => {
      const tx = db.transaction(STORE, 'readonly');
      const req = tx.objectStore(STORE).get(sourceId);
      req.onsuccess = () => resolve((req.result as CachedCatalog) ?? null);
      req.onerror = () => resolve(null);
    });
  } catch { return null; }
}

export async function cachePut(sourceId: string, items: ContentItem[]): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).put({ items, savedAt: Date.now() } satisfies CachedCatalog, sourceId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch { /* cache e bonus; sem ele o app segue normal */ }
}

export async function cacheClear(): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).clear();
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch { /* idem */ }
}

export async function cacheGetRaw<T>(key: string): Promise<T | null> {
  try {
    const db = await openDb();
    return await new Promise((resolve) => {
      const req = db.transaction(STORE, 'readonly').objectStore(STORE).get(key);
      req.onsuccess = () => resolve((req.result as T) ?? null);
      req.onerror = () => resolve(null);
    });
  } catch { return null; }
}

export async function cachePutRaw(key: string, value: unknown): Promise<void> {
  try {
    const db = await openDb();
    await new Promise<void>((resolve) => {
      const tx = db.transaction(STORE, 'readwrite');
      tx.objectStore(STORE).put(value, key);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch { /* bonus */ }
}
