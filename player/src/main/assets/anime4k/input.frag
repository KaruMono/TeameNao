#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;
uniform highp samplerExternalOES frame;
uniform mat4 transform;
in highp vec2 uv;
out vec4 pixel;
void main(){ pixel = texture(frame, (transform * vec4(uv, 0, 1)).xy); }
