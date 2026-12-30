// Spectra Noise WebGL shader background for empty chat panel (theme-reactive)
const canvas = document.querySelector("#spectra-bg");
if (canvas) {
  const gl = canvas.getContext("webgl") || canvas.getContext("experimental-webgl");
  if (gl) {
    const vertex = `
      attribute vec2 position;
      void main(){ gl_Position = vec4(position, 0.0, 1.0); }
    `;
    const fragment = `
      #ifdef GL_ES
      precision lowp float;
      #endif
      uniform vec2 uResolution;
      uniform float uTime;
      uniform float uHueShift;
      uniform float uNoise;
      uniform float uWarp;
      uniform vec3 uPrimary;
      uniform vec3 uSecondary;
      uniform vec3 uAccent;
      uniform float uColorMix;

      vec4 buf[8];
      float rand(vec2 c){ return fract(sin(dot(c, vec2(12.9898, 78.233))) * 43758.5453); }

      vec3 applyCustomColors(vec3 baseColor, vec3 p, vec3 s, vec3 a, float intensity) {
        float lum = dot(baseColor, vec3(0.299, 0.587, 0.114));
        vec3 mixCol;
        if (lum < 0.35) mixCol = mix(p, s, lum * 2.85);
        else if (lum < 0.72) mixCol = mix(s, a, (lum - 0.35) * 2.7);
        else mixCol = mix(a, vec3(1.0), (lum - 0.72) * 3.57);
        return mix(baseColor, mixCol, intensity);
      }

      vec4 sigmoid(vec4 x){ return 1.0 / (1.0 + exp(-x)); }

      vec4 cppn_fn(vec2 c, float in0, float in1, float in2){
        buf[6] = vec4(c.x, c.y, 0.3948 + in0, 0.36 + in1);
        buf[7] = vec4(0.14 + in2, length(c), 0.0, 0.0);
        buf[0] = sigmoid(mat4(vec4(6.54,-3.61,0.75,-1.13),vec4(2.45,3.16,1.22,0.06),vec4(-5.47,-6.15,1.87,-4.77),vec4(6.03,-5.54,-0.90,3.25))*buf[6]+mat4(vec4(0.84,-5.72,3.97,1.65),vec4(-0.24,0.58,-1.76,-5.35),vec4(0.),vec4(0.))*buf[7]+vec4(0.21,1.12,-1.79,5.02));
        buf[1] = sigmoid(mat4(vec4(-3.35,-6.06,0.55,-4.47),vec4(0.86,1.74,5.64,1.61),vec4(2.49,-3.50,1.71,6.35),vec4(3.31,8.20,1.13,-1.16))*buf[6]+mat4(vec4(5.24,-13.03,0.01,15.87),vec4(2.98,3.12,-0.89,-1.68),vec4(0.),vec4(0.))*buf[7]+vec4(-5.94,-6.57,-0.88,1.54));
        buf[2] = sigmoid(mat4(vec4(-15.21,8.09,-2.42,-1.93),vec4(-5.95,4.31,2.63,1.27),vec4(-7.31,6.72,5.24,5.94),vec4(5.07,8.97,-1.72,-1.15))*buf[6]+mat4(vec4(-11.96,-11.60,6.14,11.23),vec4(2.12,-6.26,-1.70,-0.70),vec4(0.),vec4(0.))*buf[7]+vec4(-4.17,-3.22,-4.57,-3.64));
        buf[3] = sigmoid(mat4(vec4(3.18,-13.73,1.87,3.23),vec4(0.64,12.76,1.91,0.50),vec4(-0.04,4.48,1.47,1.80),vec4(5.00,13.00,3.39,-4.55))*buf[6]+mat4(vec4(-0.12,7.72,-3.14,4.74),vec4(0.63,3.71,-0.81,-0.39),vec4(0.),vec4(0.))*buf[7]+vec4(-1.18,-21.62,0.78,1.23));
        buf[4] = sigmoid(mat4(vec4(5.21,-7.18,2.72,2.65),vec4(-5.60,-25.35,4.06,0.46),vec4(-10.57,24.28,21.10,37.54),vec4(4.30,-1.96,2.34,-1.37))*buf[0]+mat4(vec4(-17.65,-10.50,2.25,12.46),vec4(6.26,-502.75,-12.64,0.91),vec4(-10.98,20.74,-9.70,-0.76),vec4(5.38,1.48,-4.19,-4.84))*buf[1]+mat4(vec4(12.78,-16.34,-0.39,1.79),vec4(-30.48,-1.83,1.45,-1.11),vec4(19.87,-7.33,-42.94,-98.52),vec4(8.33,-2.73,-2.29,-36.14))*buf[2]+mat4(vec4(-16.29,3.54,-0.44,-9.44),vec4(57.50,-35.60,16.16,-4.15),vec4(-0.07,-3.86,-7.09,3.15),vec4(-12.55,-7.07,1.49,-0.82))*buf[3]+vec4(-7.67,15.92,1.32,-1.66));
        buf[5] = sigmoid(mat4(vec4(-1.41,-0.37,-3.77,-21.36),vec4(-6.21,-9.35,0.92,8.82),vec4(11.46,-22.34,13.62,-18.69),vec4(-0.34,-3.99,-2.46,-0.45))*buf[0]+mat4(vec4(7.34,-4.36,-6.30,-3.86),vec4(1.54,6.54,1.97,-0.58),vec4(6.58,-2.21,3.71,-1.37),vec4(-5.79,10.13,-2.33,-5.96))*buf[1]+mat4(vec4(-2.51,-6.66,-1.40,-0.16),vec4(-0.37,0.53,4.38,-1.30),vec4(-0.70,2.01,-5.16,-3.72),vec4(-13.56,10.48,-0.91,-2.64))*buf[2]+mat4(vec4(-8.64,6.55,-6.39,-5.59),vec4(-0.57,-1.07,36.91,5.73),vec4(14.28,3.71,7.14,-4.59),vec4(2.71,3.60,-4.36,-2.36))*buf[3]+vec4(-5.90,-4.32,1.24,8.59));
        buf[6] = sigmoid(mat4(vec4(-1.61,0.79,1.46,0.20),vec4(-28.79,-7.13,1.50,4.65),vec4(-10.94,39.66,0.74,-10.09),vec4(-0.72,-1.54,0.73,2.16))*buf[0]+mat4(vec4(3.25,21.48,-1.01,-3.31),vec4(-3.73,-3.37,-7.22,-0.23),vec4(13.18,0.79,5.33,5.68),vec4(-4.16,-17.79,-6.81,-1.64))*buf[1]+mat4(vec4(0.60,-7.80,-7.21,-2.74),vec4(-3.52,-0.12,-0.52,0.43),vec4(9.67,-22.85,2.06,0.09),vec4(-4.31,-17.73,2.51,5.30))*buf[2]+mat4(vec4(-6.54,-15.79,-6.04,-5.41),vec4(-43.59,28.55,-16.00,18.84),vec4(4.21,8.39,3.09,8.65),vec4(-5.02,-4.45,-4.47,-5.50))*buf[3]+mat4(vec4(1.69,-67.05,6.89,1.90),vec4(1.86,2.39,2.52,4.08),vec4(11.15,1.72,2.07,7.38),vec4(-4.25,-306.24,8.25,-17.13))*buf[4]+mat4(vec4(1.68,-4.58,3.85,-6.34),vec4(1.35,-1.26,9.93,2.90),vec4(-5.27,0.07,-0.13,3.32),vec4(28.34,-4.91,6.10,4.08))*buf[5]+vec4(6.68,12.52,-3.70,-4.10));
        buf[7] = sigmoid(mat4(vec4(-8.26,-4.70,5.09,0.75),vec4(8.65,-17.15,16.51,-8.88),vec4(-4.03,-2.39,-2.60,-1.98),vec4(-2.21,-1.81,-5.97,4.88))*buf[0]+mat4(vec4(6.77,3.50,-2.81,-2.70),vec4(-5.74,-0.27,1.49,-5.05),vec4(13.12,15.73,-2.93,-4.10),vec4(-14.37,-5.03,-6.25,2.98))*buf[1]+mat4(vec4(4.09,-0.94,-5.67,4.75),vec4(4.38,4.83,1.74,-3.43),vec4(2.11,0.16,-104.56,16.94),vec4(-5.22,-2.99,3.83,-1.93))*buf[2]+mat4(vec4(-5.90,1.79,-13.60,-3.80),vec4(6.65,31.91,25.16,91.81),vec4(11.84,4.15,-0.73,6.76),vec4(-6.39,4.03,6.17,-0.32))*buf[3]+mat4(vec4(3.49,-196.91,-8.92,2.81),vec4(3.48,-3.18,5.17,5.18),vec4(-2.40,15.58,1.28,2.02),vec4(-71.25,-62.44,-8.13,0.50))*buf[4]+mat4(vec4(-12.29,-11.17,-7.34,4.39),vec4(10.80,5.63,-0.93,-4.73),vec4(-12.86,-7.03,5.30,7.54),vec4(1.45,8.91,3.51,5.84))*buf[5]+vec4(2.24,-6.70,-0.98,-2.11));
        buf[0] = sigmoid(mat4(vec4(1.67,1.38,2.96,0.),vec4(-1.88,-1.48,-3.59,0.),vec4(-1.32,-1.09,-2.31,0.),vec4(0.26,0.23,0.44,0.))*buf[0]+mat4(vec4(-0.62,-0.59,-0.91,0.),vec4(0.17,0.18,0.18,0.),vec4(-2.96,-2.58,-4.90,0.),vec4(1.41,1.18,2.51,0.))*buf[1]+mat4(vec4(-1.25,-1.05,-2.16,0.),vec4(-0.72,-0.52,-1.43,0.),vec4(0.15,0.15,0.27,0.),vec4(0.94,0.88,1.27,0.))*buf[2]+mat4(vec4(-2.42,-1.96,-4.35,0.),vec4(-22.68,-18.05,-41.95,0.),vec4(0.63,0.54,1.10,0.),vec4(-1.54,-1.30,-2.64,0.))*buf[3]+mat4(vec4(-0.49,-0.39,-0.91,0.),vec4(0.95,0.79,1.64,0.),vec4(0.30,0.15,0.86,0.),vec4(1.18,0.94,2.17,0.))*buf[4]+mat4(vec4(0.35,0.32,0.59,0.),vec4(-0.58,-0.48,-1.06,0.),vec4(2.52,1.99,4.68,0.),vec4(0.13,0.08,0.30,0.))*buf[5]+mat4(vec4(-1.77,-1.40,-3.33,0.),vec4(3.16,2.63,5.37,0.),vec4(-3.17,-2.61,-5.54,0.),vec4(-2.85,-2.24,-5.30,0.))*buf[6]+mat4(vec4(1.52,1.22,2.84,0.),vec4(1.52,1.26,2.68,0.),vec4(2.97,2.43,5.23,0.),vec4(2.22,1.88,3.80,0.))*buf[7]+vec4(-1.54,-3.61,0.24,0.));
        return vec4(buf[0].xyz, 1.0);
      }

      void main(){
        vec2 uv = gl_FragCoord.xy / uResolution.xy * 2.0 - 1.0;
        uv.y *= -1.0;
        uv += uWarp * vec2(sin(uv.y * 6.283 + uTime * 0.5), cos(uv.x * 6.283 + uTime * 0.5)) * 0.05;
        vec4 col = cppn_fn(uv, 0.1 * sin(0.3 * uTime), 0.1 * sin(0.69 * uTime), 0.1 * sin(0.44 * uTime));
        col.rgb = applyCustomColors(col.rgb, uPrimary, uSecondary, uAccent, uColorMix);
        col.rgb += (rand(gl_FragCoord.xy + uTime) - 0.5) * uNoise;
        gl_FragColor = vec4(clamp(col.rgb, 0.0, 1.0), 1.0);
      }
    `;

    const compile = (type, src) => {
      const s = gl.createShader(type);
      gl.shaderSource(s, src);
      gl.compileShader(s);
      return gl.getShaderParameter(s, gl.COMPILE_STATUS) ? s : null;
    };
    const vs = compile(gl.VERTEX_SHADER, vertex);
    const fs = compile(gl.FRAGMENT_SHADER, fragment);
    const prog = vs && fs ? gl.createProgram() : null;
    if (prog) {
      gl.attachShader(prog, vs);
      gl.attachShader(prog, fs);
      gl.linkProgram(prog);
      gl.useProgram(prog);

      const buf = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, buf);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
      const pos = gl.getAttribLocation(prog, "position");
      gl.enableVertexAttribArray(pos);
      gl.vertexAttribPointer(pos, 2, gl.FLOAT, false, 0, 0);

      const u = {
        time: gl.getUniformLocation(prog, "uTime"),
        res: gl.getUniformLocation(prog, "uResolution"),
        noise: gl.getUniformLocation(prog, "uNoise"),
        warp: gl.getUniformLocation(prog, "uWarp"),
        p: gl.getUniformLocation(prog, "uPrimary"),
        s: gl.getUniformLocation(prog, "uSecondary"),
        a: gl.getUniformLocation(prog, "uAccent"),
        mix: gl.getUniformLocation(prog, "uColorMix"),
      };

      const palettes = {
        purple: [[0.40, 0.31, 0.64], [0.82, 0.74, 1.00], [1.00, 0.85, 0.89]],
        blue:   [[0.04, 0.34, 0.82], [0.66, 0.78, 0.98], [0.77, 0.93, 0.82]],
        green:  [[0.22, 0.42, 0.13], [0.61, 0.84, 0.49], [0.74, 0.92, 0.92]],
        red:    [[0.70, 0.15, 0.12], [0.95, 0.72, 0.71], [1.00, 0.87, 0.67]],
        orange: [[0.55, 0.31, 0.00], [1.00, 0.72, 0.44], [0.86, 0.91, 0.69]],
        teal:   [[0.00, 0.42, 0.42], [0.50, 0.84, 0.83], [0.83, 0.89, 1.00]],
      };

      const applyPalette = () => {
        const theme = document.body.dataset.theme || "purple";
        const isDark = document.body.classList.contains("dark");
        const pal = palettes[theme] || palettes.purple;
        const dim = isDark ? 0.65 : 1.0;
        gl.uniform3f(u.p, pal[0][0] * dim, pal[0][1] * dim, pal[0][2] * dim);
        gl.uniform3f(u.s, pal[1][0] * dim, pal[1][1] * dim, pal[1][2] * dim);
        gl.uniform3f(u.a, pal[2][0] * dim, pal[2][1] * dim, pal[2][2] * dim);
        gl.uniform1f(u.mix, 0.92);
      };

      const resize = () => {
        const parent = canvas.parentElement;
        if (!parent) return;
        const w = Math.max(1, parent.clientWidth);
        const h = Math.max(1, parent.clientHeight);
        canvas.width = w;
        canvas.height = h;
        gl.viewport(0, 0, w, h);
        gl.uniform2f(u.res, w, h);
      };

      applyPalette();
      resize();
      window.addEventListener("resize", resize);
      new MutationObserver(applyPalette).observe(document.body, {
        attributes: true,
        attributeFilter: ["class", "data-theme"],
      });

      const start = performance.now();
      const render = () => {
        const shell = document.querySelector("#app-shell");
        if (!shell?.classList.contains("chat-open")) {
          if (canvas.width !== canvas.parentElement?.clientWidth || canvas.height !== canvas.parentElement?.clientHeight) {
            resize();
          }
          gl.uniform1f(u.time, ((performance.now() - start) / 1000) * 0.45);
          gl.uniform1f(u.noise, 0.03);
          gl.uniform1f(u.warp, 0.6);
          gl.drawArrays(gl.TRIANGLES, 0, 3);
        }
        requestAnimationFrame(render);
      };
      requestAnimationFrame(render);
    }
  }
}
