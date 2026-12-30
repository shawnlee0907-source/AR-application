attribute vec4 a_Position;
attribute vec3 a_Normal;
uniform mat4 u_ModelViewProjection;
uniform mat4 u_ModelView;
varying vec3 v_Normal;

void main() {
  v_Normal = (u_ModelView * vec4(a_Normal, 0.0)).xyz;
  gl_Position = u_ModelViewProjection * a_Position;
}
