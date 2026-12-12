package com.eanyatonic.cctvViewer;

/**
 * Pure aspect-ratio scaling calculations for native TV video playback.
 */
public final class VideoScaler {

    public static final int SCALE_FIT = 0;
    public static final int SCALE_FILL = 1;
    public static final int SCALE_ZOOM = 2;

    private VideoScaler() {
    }

    public static int nextMode(int currentMode) {
        return (currentMode + 1) % 3;
    }

    public static String modeLabel(int mode) {
        switch (mode) {
            case SCALE_FILL:
                return "画面比例：铺满";
            case SCALE_ZOOM:
                return "画面比例：裁切全屏";
            default:
                return "画面比例：原始比例";
        }
    }

    /**
     * Computes target [width, height] inside a container for the given video dimensions & scale mode.
     */
    public static int[] computeSize(
            int containerW, int containerH,
            int videoW, int videoH,
            float pixelAspect, int scaleMode) {
        if (containerW <= 0 || containerH <= 0 || videoW <= 0 || videoH <= 0) {
            return new int[]{Math.max(0, containerW), Math.max(0, containerH)};
        }
        float safePar = pixelAspect > 0f ? pixelAspect : 1f;
        int targetW = containerW;
        int targetH = containerH;
        if (scaleMode != SCALE_FILL) {
            float videoRatio = (videoW * safePar) / (float) videoH;
            float containerRatio = containerW / (float) containerH;
            if (scaleMode == SCALE_ZOOM) {
                if (videoRatio > containerRatio) {
                    targetH = containerH;
                    targetW = Math.round(containerH * videoRatio);
                } else {
                    targetW = containerW;
                    targetH = Math.round(containerW / videoRatio);
                }
            } else { // SCALE_FIT
                if (videoRatio > containerRatio) {
                    targetW = containerW;
                    targetH = Math.round(containerW / videoRatio);
                } else {
                    targetH = containerH;
                    targetW = Math.round(containerH * videoRatio);
                }
            }
        }
        return new int[]{targetW, targetH};
    }
}
