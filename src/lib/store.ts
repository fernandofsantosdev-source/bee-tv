import type { HistoryEntry, Profile, Source } from '../types';

const KEY = 'nexus-tv:v1';

export interface ImageSettings {
  preset: string; brightness: number; contrast: number; saturation: number; sharpness: number; aspect: string;
}
export const defaultImage: ImageSettings = { preset: 'original', brightness: 100, contrast: 100, saturation: 100, sharpness: 0, aspect: 'original' };

export interface AudioSettings {
  preset: string; bands: number[]; bass: number; surround: number; loudness: number;
  subSize: 'p' | 'm' | 'g'; subBg: boolean;
}
export const defaultAudio: AudioSettings = {
  preset: 'normal', bands: [0, 0, 0, 0, 0], bass: 0, surround: 0, loudness: 0,
  subSize: 'm', subBg: true,
};

export interface AppState {
  sources: Source[];
  favorites: string[];
  history: HistoryEntry[];
  profiles: Profile[];
  activeProfile: string;
  settings: { autoplayNext: boolean; buffer: 'low' | 'normal' | 'high'; theme: string; audio: AudioSettings; language: 'pt-BR'; image: ImageSettings; playerEngine: 'screen' | 'web' | 'native' };
}

export const defaultState: AppState = {
  sources: [],
  favorites: [],
  history: [],
  profiles: [{ id: 'p1', name: 'Principal', color: '#FFC400' }],
  activeProfile: 'p1',
  settings: { autoplayNext: true, buffer: 'normal', theme: 'bumblebee', audio: { ...defaultAudio }, language: 'pt-BR', image: { ...defaultImage }, playerEngine: 'screen' },
};

export function loadState(storage: Pick<Storage, 'getItem'> = localStorage): AppState {
  try {
    const raw = storage.getItem(KEY);
    if (!raw) return structuredClone(defaultState);
    const parsed = JSON.parse(raw);
    const base = structuredClone(defaultState);
    const merged = { ...base, ...parsed, settings: { ...base.settings, ...(parsed.settings ?? {}),
      theme: !parsed.settings?.theme || parsed.settings.theme === 'dark' ? 'bumblebee' : parsed.settings.theme,
      image: { ...defaultImage, ...(parsed.settings?.image ?? {}) },
      audio: { ...defaultAudio, ...(parsed.settings?.audio ?? {}) },
      // v5.5: player nativo em tela propria vira o padrao (quem tinha o
      // reserva como padrao migra; da pra voltar em Configuracoes).
      playerEngine: !parsed.settings?.playerEngine || parsed.settings.playerEngine === 'web'
        ? 'screen' : parsed.settings.playerEngine } };
    return merged;
  } catch {
    return structuredClone(defaultState);
  }
}

export function saveState(state: AppState, storage: Pick<Storage, 'setItem'> = localStorage) {
  storage.setItem(KEY, JSON.stringify(state));
}

export function toggleFavorite(state: AppState, itemId: string): AppState {
  const favorites = state.favorites.includes(itemId)
    ? state.favorites.filter((f) => f !== itemId)
    : [...state.favorites, itemId];
  return { ...state, favorites };
}

export function upsertHistory(state: AppState, entry: HistoryEntry): AppState {
  const history = [entry, ...state.history.filter((h) => h.itemId !== entry.itemId)].slice(0, 60);
  return { ...state, history };
}
