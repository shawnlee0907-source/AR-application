precision mediump float;
uniform vec4 u_BaseColor;
varying vec3 v_Normal;

void main() {
  vec3 n = normalize(v_Normal);
  float diffuse = max(dot(n, normalize(vec3(0.35, 0.8, 0.5))), 0.0);
  float shade = 0.35 + 0.65 * diffuse;
  gl_FragColor = vec4(u_BaseColor.rgb * shade, u_BaseColor.a);
}
