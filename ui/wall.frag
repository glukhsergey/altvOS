#version 300 es
precision highp float;
uniform sampler2D artwork;
uniform sampler2D softArtwork;
uniform vec3 layer;
in vec2 uv;
out vec4 color;

void main() {
    vec2 p = vec2(uv.x, 1. - uv.y);
    vec3 rgb;
    if (layer.x == 1.) {
        rgb = texture(softArtwork, p).rgb;
    } else {
        rgb = texture(artwork, p).rgb;
        if (layer.x > 0.) rgb = mix(rgb, texture(softArtwork, p).rgb, layer.x);
    }
    rgb *= 1. - layer.z;
    color = vec4(mix(rgb, vec3(16.,14.,18.)/255., layer.y * (187./255.)), 1.);
}
