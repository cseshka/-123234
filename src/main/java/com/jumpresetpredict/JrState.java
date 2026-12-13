package com.jumpresetpredict;

public enum JrState {
    WAIT("WAIT", 0xAAAAAA),
    READY("READY", 0xFFD84D),
    JUMP_NOW("JUMP NOW!", 0x4DFF6A),
    MISSED("MISSED", 0xFF4D4D),
    NO_TARGET("NO TARGET", 0x777777);

    public final String label;
    public final int rgb;

    JrState(String label, int rgb) {
        this.label = label;
        this.rgb = rgb;
    }
}
