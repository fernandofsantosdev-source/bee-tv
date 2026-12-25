package br.com.nexustv.app;

import android.view.View;

/**
 * Proporção do vídeo aplicada como escala na própria superfície.
 * O resizeMode do PlayerView e o setAspectRatio do VLC nem sempre
 * mexem no vídeo em TV box; escalar a View sempre funciona e o
 * efeito é visível na hora, com o painel ainda aberto.
 *
 * Índices: 0 Original, 1 Preencher tela, 2 Esticar,
 *          3 16:9, 4 4:3, 5 21:9 Cinema.
 */
public class BeeAspect {

    public static void apply(View videoView, int index,
                             float videoAspect, float screenAspect) {
        if (videoView == null) return;
        if (videoAspect <= 0f) videoAspect = 16f / 9f;
        if (screenAspect <= 0f) screenAspect = 16f / 9f;
        float scaleX = 1f;
        float scaleY = 1f;
        switch (index) {
            case 1: {
                // Preencher: escala uniforme até cobrir a tela, corta bordas.
                float s = Math.max(screenAspect / videoAspect,
                    videoAspect / screenAspect);
                scaleX = s;
                scaleY = s;
                break;
            }
            case 2: {
                // Esticar: força a tela toda, distorce se precisar.
                if (videoAspect < screenAspect) {
                    scaleX = screenAspect / videoAspect;
                } else {
                    scaleY = videoAspect / screenAspect;
                }
                break;
            }
            case 3:
            case 4:
            case 5: {
                float target = index == 3 ? 16f / 9f
                    : index == 4 ? 4f / 3f : 21f / 9f;
                scaleX = Math.min(target, screenAspect) / videoAspect;
                scaleY = scaleX * videoAspect / target;
                break;
            }
            default:
                break;
        }
        videoView.setPivotX(videoView.getWidth() / 2f);
        videoView.setPivotY(videoView.getHeight() / 2f);
        videoView.setScaleX(scaleX);
        videoView.setScaleY(scaleY);
    }
}
