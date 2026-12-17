package com.tct.auditor.core;

/** The "What This Tool Does" card: four plain-English sections. */
public final class UtilityGuide {
    public final String title;
    public final String purpose;
    public final String[] whenToUse;
    public final String[] cannotDo;
    public final String confidence;

    public UtilityGuide(String title, String purpose, String[] whenToUse, String[] cannotDo, String confidence) {
        this.title = title;
        this.purpose = purpose;
        this.whenToUse = whenToUse;
        this.cannotDo = cannotDo;
        this.confidence = confidence;
    }
}
