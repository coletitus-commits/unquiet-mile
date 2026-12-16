package com.unquietmile.app.field.ar

import android.opengl.GLES20
import android.util.Log

/** GLSL for the Field. OpenGL ES 2.0 so it runs on any ARCore phone. */
object Shaders {

    private const val NOISE = """
        float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float vnoise(vec2 p) {
            vec2 i = floor(p); vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x),
                       mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x), u.y);
        }
        float fbm(vec2 p) {
            float v = 0.0; float a = 0.5;
            for (int i = 0; i < 4; i++) { v += a * vnoise(p); p = p * 2.03 + vec2(1.7, 9.2); a *= 0.5; }
            return v;
        }
    """

    const val BG_VERTEX = """
        attribute vec2 aPos;
        attribute vec2 aTex;
        varying vec2 vTex;
        varying vec2 vScreen;
        void main() {
            vTex = aTex;
            vScreen = aPos * 0.5 + 0.5;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """

    /**
     * The live camera picture, turned into the Veil: colder and darker, drifting fog, a slow
     * ripple, motes of light, frost at the edges. With the lantern lit everything outside the
     * beam sinks into darkness, but the outlines of real things (kerbs, steps, posts) are traced
     * faintly so real-world hazards stay visible.
     */
    const val BG_FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision highp float;
        uniform samplerExternalOES uTex;
        varying vec2 vTex;
        varying vec2 vScreen;
        uniform float uVeil;
        uniform float uLantern;
        uniform float uTime;
        uniform float uFog;
        uniform float uTremor;
        uniform float uFrost;
        uniform float uDeepen;
        uniform float uFlicker;
        uniform vec2 uLight;
        uniform float uLightR;
        uniform float uAspect;
        uniform vec2 uTexel;
        $NOISE
        float lum(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
        void main() {
            vec3 raw = texture2D(uTex, vTex).rgb;
            if (uVeil < 0.002) { gl_FragColor = vec4(raw, 1.0); return; }
            vec2 sp = vScreen * vec2(uAspect, 1.0);
            // Ripple: a slow breathing warp, stronger during a tremor and while crossing over.
            float xover = uVeil * (1.0 - uVeil) * 4.0;
            float amp = (0.0016 + 0.010 * uTremor + 0.010 * xover) * uVeil;
            vec2 warp = vec2(sin(sp.y * 18.0 + uTime * 1.7) + 0.5 * sin(sp.y * 41.0 - uTime * 2.9),
                             cos(sp.x * 15.0 + uTime * 1.3)) * amp;
            vec2 tc = vTex + warp;
            vec3 c = texture2D(uTex, tc).rgb;
            // Edges of real things, from a cheap gradient of brightness.
            float lx = lum(texture2D(uTex, tc + vec2(uTexel.x, 0.0)).rgb) - lum(texture2D(uTex, tc - vec2(uTexel.x, 0.0)).rgb);
            float ly = lum(texture2D(uTex, tc + vec2(0.0, uTexel.y)).rgb) - lum(texture2D(uTex, tc - vec2(0.0, uTexel.y)).rgb);
            float edge = smoothstep(0.06, 0.28, abs(lx) + abs(ly));

            float l = lum(c);
            vec3 v = mix(vec3(l), c, 0.22) * vec3(0.70, 0.86, 0.96);
            v = pow(v, vec3(1.15)) * (0.66 - 0.25 * uDeepen);
            // Fog drifting across the scene, thicker low down.
            float n = fbm(sp * 2.6 + vec2(uTime * 0.035, uTime * 0.011));
            float n2 = fbm(sp * 5.0 - vec2(uTime * 0.05, 0.0));
            float low = 1.0 - smoothstep(0.1, 0.75, vScreen.y);
            float fog = (0.16 + 0.22 * low + 0.5 * uFog) * smoothstep(0.38, 0.85, n * 0.7 + n2 * 0.45);
            v = mix(v, vec3(0.50, 0.58, 0.64) * 0.75, clamp(fog, 0.0, 0.85));
            // Ghostly outlines of the real world.
            v += vec3(0.35, 0.55, 0.60) * edge * 0.22;
            // Motes: sparse points that swell and fade.
            vec2 g = sp * 22.0 + vec2(0.0, uTime * 0.25);
            vec2 cell = floor(g);
            float h = hash(cell);
            vec2 at = vec2(hash(cell + 3.1), hash(cell + 7.7));
            float mote = (1.0 - smoothstep(0.0, 0.09, length(fract(g) - at))) * step(0.93, h) * (0.5 + 0.5 * sin(uTime * 2.0 + h * 40.0));
            v += vec3(0.6, 0.8, 0.85) * mote * 0.5;
            // Vignette, and frost creeping in.
            float d = length((vScreen - 0.5) * vec2(uAspect, 1.0));
            v *= 1.0 - smoothstep(0.32, 0.95, d) * 0.72;
            float frost = uFrost * smoothstep(0.25, 0.75, d + (fbm(sp * 9.0) - 0.5) * 0.35);
            v = mix(v, vec3(0.80, 0.90, 1.0), frost * 0.55);

            // The lantern: darkness everywhere but the beam.
            if (uLantern > 0.001) {
                float ld = length((vScreen - uLight) * vec2(uAspect, 1.0));
                float r = uLightR * (0.94 + 0.06 * uFlicker);
                float beam = 1.0 - smoothstep(r * 0.45, r, ld + (vnoise(sp * 9.0 + uTime * 1.5) - 0.5) * 0.03);
                vec3 dark = v * 0.20 + vec3(0.30, 0.48, 0.52) * edge * 0.30 + vec3(0.012, 0.016, 0.02);
                vec3 warm = c * vec3(1.18, 0.93, 0.66) * (0.78 + 0.32 * uFlicker);
                warm = mix(warm, warm * vec3(1.0, 0.9, 0.8), fog * 0.6) + vec3(0.09, 0.05, 0.0) * beam;
                vec3 lv = mix(dark, warm, beam);
                v = mix(v, lv, uLantern);
            }
            gl_FragColor = vec4(mix(raw, v, uVeil), 1.0);
        }
    """

    const val SPRITE_VERTEX = """
        uniform mat4 uMvp;
        attribute vec3 aPos;
        attribute vec2 aUv;
        varying vec2 vUv;
        void main() { vUv = aUv; gl_Position = uMvp * vec4(aPos, 1.0); }
    """

    /** Shared by every drawn thing: how present it is given the Veil, lantern and its state. */
    private const val PRESENCE = """
        uniform float uAlpha;
        uniform float uForm;
        uniform float uConcealed;
        uniform float uLanternK;
        uniform float uDarkFloor;
        uniform vec2 uLightPx;
        uniform float uLightRpx;
        float beamAt() {
            float ld = distance(gl_FragCoord.xy, uLightPx);
            return (1.0 - smoothstep(uLightRpx * 0.45, uLightRpx, ld)) * uLanternK;
        }
        float presence(vec2 cellUv) {
            float lit = beamAt();
            float vis = uAlpha;
            vis *= mix(1.0, lit, uConcealed);
            vis *= mix(1.0, mix(uDarkFloor, 1.0, lit), uLanternK);
            // Forming and scattering: a speckled dissolve, not a plain fade.
            float h = hash(floor(cellUv * 48.0));
            vis *= smoothstep(h - 0.15, h + 0.15, uForm * 1.3 - 0.15);
            return vis;
        }
    """

    const val SPRITE_FRAGMENT = """
        precision highp float;
        uniform sampler2D uTex;
        varying vec2 vUv;
        uniform float uTime;
        uniform float uWobble;
        uniform float uGlow;
        uniform float uEyes;
        uniform float uTint;
        $NOISE
        $PRESENCE
        void main() {
            vec2 uv = vUv;
            uv.x += sin(uv.y * 9.0 + uTime * 2.3) * 0.03 * uWobble * uv.y;
            uv.x += (vnoise(vec2(uv.y * 6.0, uTime * 0.8)) - 0.5) * 0.02 * uWobble;
            vec4 t = texture2D(uTex, uv);
            if (t.a < 0.003) discard;
            vec3 col = t.rgb;
            // Glowing eyes are painted pure red-orange in the sprite; light them up on demand.
            float eye = step(0.7, t.r) * step(t.g, 0.4) * step(t.b, 0.3);
            col += vec3(1.0, 0.35, 0.08) * eye * uEyes * (1.2 + 0.4 * sin(uTime * 6.0));
            col *= 1.0 + uGlow * (0.25 + 0.15 * sin(uTime * 2.2));
            col = mix(col, col * vec3(0.75, 0.9, 1.15), uTint);
            float vis = presence(vUv);
            gl_FragColor = vec4(col * vis, t.a * vis);
        }
    """

    /** The inside of the doorway: a turning pool, murky when shut, bright when open. */
    const val PORTAL_FRAGMENT = """
        precision highp float;
        varying vec2 vUv;
        uniform float uTime;
        uniform float uOpen;
        $NOISE
        $PRESENCE
        void main() {
            vec2 uv = vUv;
            // Round-topped arch opening: matches the frame sprite.
            vec2 c = vec2(0.5, 0.44);
            bool inside = (uv.y < c.y) ? distance(uv, c) < 0.29 : (abs(uv.x - 0.5) < 0.29 && uv.y < 0.965);
            if (!inside) discard;
            vec2 p = (uv - vec2(0.5, 0.58)) * vec2(1.0, 0.75);
            float r = length(p);
            float a = atan(p.y, p.x);
            float spin = a + uTime * (0.4 + 1.6 * uOpen) + r * (6.0 + 8.0 * uOpen);
            float s = fbm(vec2(cos(spin), sin(spin)) * 1.6 + r * 3.0 - uTime * 0.2);
            vec3 shut = vec3(0.03, 0.04, 0.06) + vec3(0.10, 0.12, 0.16) * s;
            vec3 open = mix(vec3(0.15, 0.05, 0.35), vec3(0.25, 0.85, 0.80), s) * (1.4 - r * 1.2) + vec3(0.9, 0.95, 1.0) * pow(1.0 - clamp(r * 2.2, 0.0, 1.0), 4.0);
            vec3 col = mix(shut, open, uOpen);
            float vis = presence(vUv) * (0.82 + 0.18 * uOpen);
            gl_FragColor = vec4(col * vis, vis * (0.88 + 0.12 * uOpen));
        }
    """

    const val MESH_VERTEX = """
        uniform mat4 uMvp;
        uniform mat4 uModel;
        attribute vec3 aPos;
        attribute vec3 aNormal;
        varying vec3 vN;
        varying vec2 vUv;
        void main() {
            vN = normalize((uModel * vec4(aNormal, 0.0)).xyz);
            vUv = aPos.xy + 0.5;
            gl_Position = uMvp * vec4(aPos, 1.0);
        }
    """

    /** The floating artifact: faceted brass and glass, lit from above with a cold rim. */
    const val MESH_FRAGMENT = """
        precision highp float;
        varying vec3 vN;
        varying vec2 vUv;
        uniform vec3 uViewDir;
        uniform float uTime;
        $NOISE
        $PRESENCE
        void main() {
            vec3 n = normalize(vN);
            float diff = max(dot(n, normalize(vec3(0.3, 1.0, 0.4))), 0.0);
            float rim = pow(1.0 - abs(dot(n, -uViewDir)), 2.0);
            vec3 brass = vec3(0.80, 0.62, 0.30);
            vec3 col = brass * (0.25 + 0.85 * diff) + vec3(0.45, 0.95, 0.90) * rim * (0.8 + 0.3 * sin(uTime * 3.0));
            float vis = presence(vUv);
            gl_FragColor = vec4(col * vis, vis);
        }
    """

    fun program(vs: String, fs: String): Int {
        val v = compile(GLES20.GL_VERTEX_SHADER, vs)
        val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, v)
        GLES20.glAttachShader(p, f)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) {
            val msg = GLES20.glGetProgramInfoLog(p)
            Log.e("FieldGL", "link failed: $msg")
            throw IllegalStateException("Shader link failed: $msg")
        }
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src.trimIndent())
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) {
            val msg = GLES20.glGetShaderInfoLog(s)
            Log.e("FieldGL", "compile failed: $msg\n$src")
            throw IllegalStateException("Shader compile failed: $msg")
        }
        return s
    }
}
