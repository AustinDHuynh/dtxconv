package dev.dtxconv.transcribe;

/** DTX drum lanes: channel, source stem, and the longest keysound slice it may own. */
public enum Lane {
    HH(0x11, "hh", 1.0),
    SD(0x12, "snare", 1.5),
    BD(0x13, "kick", 1.0),
    HT(0x14, "toms", 2.0),
    LT(0x15, "toms", 2.0),
    CY(0x16, "crash", 6.0),
    FT(0x17, "toms", 2.0),
    HHO(0x18, "hh", 2.0),
    RD(0x19, "ride", 4.0),
    LC(0x1A, "crash", 6.0),
    LP(0x1B, "hh", 1.0),
    LBD(0x1C, "kick", 1.0);

    public final int channel;
    public final String stem;
    public final double maxSlice;

    Lane(int channel, String stem, double maxSlice) {
        this.channel = channel;
        this.stem = stem;
        this.maxSlice = maxSlice;
    }

    /** Lanes hit by the same limb/pad cannot sound twice at one instant. */
    public Lane pad() {
        return this == HHO ? HH : this;
    }
}
