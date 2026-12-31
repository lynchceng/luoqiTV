package com.luoqi.mobile.util;

/**
 * 手机端全屏旋转跟随策略（参考 CatTV PhonePlaybackRotation）：
 * 只有「握持方向发生变化」才自动展开或收起全屏，避免点击全屏按钮后被当前横屏姿态反复触发。
 * 仅用于 ui-mobile。
 */
public final class MobilePlaybackRotation {
    public enum Tilt { PORTRAIT, LANDSCAPE }
    public enum Action { COLLAPSE, EXPAND }

    private boolean following;
    private boolean landscapeHeld;
    private boolean autoCollapsed;

    public void enterFullscreen(boolean follow) {
        following = follow;
        autoCollapsed = false;
    }

    public void leaveFullscreen(boolean landscape) {
        if (!autoCollapsed && landscape) landscapeHeld = true;
        following = false;
    }

    public void reset() {
        following = false;
        autoCollapsed = false;
        landscapeHeld = false;
    }

    public boolean shouldResumeFollowing() {
        return autoCollapsed;
    }

    /** 根据新的握持方向决定是否自动展开/收起全屏。 */
    public Action onTilt(Tilt tilt, boolean fullscreen, boolean inline, boolean rotateToExpand) {
        if (tilt == Tilt.PORTRAIT) {
            boolean turnedUpright = landscapeHeld;
            landscapeHeld = false;
            if (turnedUpright && fullscreen && following) {
                autoCollapsed = true;
                return Action.COLLAPSE;
            }
        } else if (!landscapeHeld) {
            if (fullscreen) {
                landscapeHeld = true;
            } else if (inline && (autoCollapsed || rotateToExpand)) {
                landscapeHeld = true;
                return Action.EXPAND;
            }
        }
        return null;
    }

    public static Tilt tilt(int degrees) {
        if (degrees >= 70 && degrees <= 110) return Tilt.LANDSCAPE;
        if (degrees >= 250 && degrees <= 290) return Tilt.LANDSCAPE;
        if (degrees <= 20 || (degrees >= 160 && degrees <= 200) || degrees >= 340) return Tilt.PORTRAIT;
        return null;
    }

    public static Tilt tiltFromOrientation(int orientation) {
        return orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ? Tilt.LANDSCAPE : Tilt.PORTRAIT;
    }
}
