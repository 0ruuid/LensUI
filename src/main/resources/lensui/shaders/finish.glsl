#ifndef OIT_ALPHA_ONLY
layout(location=0) out vec4 fragColor;
#endif
void lensFinish(vec4 color) {
#ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
#else
#ifdef OIT_ACCUMULATE
#ifndef LENS_FOG_FIRST
    color = sampleColorForAccumulation(color);
#endif
#endif
#ifdef LENS_WORLD
    vec4 fog = FogColor;
#if defined(OIT_ACCUMULATE) && !defined(LENS_FOG_FIRST)
    fog.rgb *= color.a;
#endif
    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance,
        FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fog);
#endif
#ifdef OIT_ACCUMULATE
#ifdef LENS_FOG_FIRST
    color = sampleColorForAccumulation(color);
#endif
#endif
    fragColor = color;
#endif
}
