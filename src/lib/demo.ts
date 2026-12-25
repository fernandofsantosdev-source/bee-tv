import type { ContentItem } from '../types';

/**
 * Conteúdo de demonstração próprio, com streams públicos de teste
 * disponibilizados legalmente (Mux, Apple e Google sample videos).
 * Nenhum canal comercial ou lista de terceiros.
 */
export const DEMO_SOURCE_ID = 'demo';

export const demoItems: ContentItem[] = [
  {
    id: 'demo:live:mux', kind: 'live', name: 'BEE Demo — Stream de teste (Mux)',
    url: 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8',
    category: 'Demonstração', tvgId: 'nexus.demo',
    description: 'Stream HLS público de teste da Mux, para validar o player.',
    sourceId: DEMO_SOURCE_ID,
  },
  {
    id: 'demo:live:apple', kind: 'live', name: 'BEE Demo — BipBop (Apple)',
    url: 'https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8',
    category: 'Demonstração', tvgId: 'nexus.bipbop',
    description: 'Stream HLS de exemplo da Apple, com múltiplas qualidades.',
    sourceId: DEMO_SOURCE_ID,
  },
  {
    id: 'demo:movie:bbb', kind: 'movie', name: 'Big Buck Bunny',
    url: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4',
    logo: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg',
    category: 'Animação', description: 'Curta de animação open movie da Blender Foundation (CC-BY).',
    year: '2008', duration: '9min 56s', sourceId: DEMO_SOURCE_ID,
  },
  {
    id: 'demo:movie:sintel', kind: 'movie', name: 'Sintel',
    url: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4',
    logo: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/Sintel.jpg',
    category: 'Fantasia', description: 'Curta open movie da Blender Foundation (CC-BY).',
    year: '2010', duration: '14min 48s', sourceId: DEMO_SOURCE_ID,
  },
  {
    id: 'demo:movie:tos', kind: 'movie', name: 'Tears of Steel',
    url: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4',
    logo: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/TearsOfSteel.jpg',
    category: 'Ficção científica', description: 'Curta open movie da Blender Foundation (CC-BY).',
    year: '2012', duration: '12min 14s', sourceId: DEMO_SOURCE_ID,
  },
  {
    id: 'demo:movie:ed', kind: 'movie', name: 'Elephants Dream',
    url: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4',
    logo: 'https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/images/ElephantsDream.jpg',
    category: 'Animação', description: 'Primeiro open movie da Blender Foundation (CC-BY).',
    year: '2006', duration: '10min 53s', sourceId: DEMO_SOURCE_ID,
  },
];
