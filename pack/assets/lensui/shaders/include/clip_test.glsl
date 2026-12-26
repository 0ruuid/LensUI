flat in vec4 lensClip;

bool lensClipped() {
    return any(lessThan(gl_FragCoord.xy, lensClip.xy)) || any(greaterThanEqual(gl_FragCoord.xy, lensClip.zw));
}
