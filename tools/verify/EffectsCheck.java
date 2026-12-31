package com.tetogotchi.client;

public final class EffectsCheck {
    public static void run() {
        if (AffectionOverlay.alpha(0) != 0 || AffectionOverlay.alpha(180) != 54
                || AffectionOverlay.alpha(1800) != 0 || AffectionOverlay.alpha(5000) != 0) throw new AssertionError("Alpha");
        for (int i = 181; i <= 1800; i++) {
            if (AffectionOverlay.alpha(i) > AffectionOverlay.alpha(i - 1)) throw new AssertionError("Fade");
        }
        for (int i=0; i<=1000; i++) {
            float u=i/1000F;
            int pink=AffectionOverlay.kissAlpha(u), green=AffectionOverlay.healAlpha(u);
            if (pink<0 || pink>105 || green<0 || green>64 || u<=.42F && green>0
                    || i>0 && i<=810 && (pink<AffectionOverlay.kissAlpha((i-1)/1000F)
                    || AffectionOverlay.closeness(u)<AffectionOverlay.closeness((i-1)/1000F))) throw new AssertionError("Effect "+i);
        }
        if (AffectionOverlay.healAlpha(.55F)!=64 || AffectionOverlay.healAlpha(1)!=0 || AffectionOverlay.kissAlpha(1)!=0
                || AffectionOverlay.kissAlpha(.81F)!=105 || AffectionOverlay.closeness(1)!=0) throw new AssertionError("Effect peak or release");
        System.out.println("Pink fade: 54 to 0, 1620 intervals; long kiss and healing: 1001 samples OK");
    }
}
