// Run from the project root: c++ -std=c++17 src/test/opengl/camera-transition.cpp -framework OpenGL -o build/camera-test && build/camera-test
// Exercise the resource pack's actual GLSL in an offscreen macOS context. No game or server needed.
#define GL_SILENCE_DEPRECATION
#include <OpenGL/OpenGL.h>
#include <OpenGL/gl3.h>
#include <cmath>
#include <fstream>
#include <iostream>
#include <sstream>
#include <vector>

int main() {
    CGLPixelFormatAttribute attrs[] = {kCGLPFAOpenGLProfile, (CGLPixelFormatAttribute)0x4100, (CGLPixelFormatAttribute)0};
    CGLPixelFormatObj format;
    GLint count;
    CGLContextObj ctx;
    if (CGLChoosePixelFormat(attrs, &format, &count) || !count || CGLCreateContext(format, nullptr, &ctx) || CGLSetCurrentContext(ctx)) {
        std::cerr << "No offscreen OpenGL context\n"; return 2;
    }
    std::ifstream file("pack/assets/lensui/shaders/include/stage.glsl");
    std::string line;
    std::ostringstream source;
    source << "#version 330\nin vec3 eye; in vec3 point; ivec3 CameraBlockPos; vec3 CameraOffset; vec2 ScreenSize; out vec4 measured;\n";
    while (std::getline(file,line)) if (line.find("#moj_import") != 0) source << line << '\n';
    source << R"(
    void main() {
        CameraBlockPos = ivec3(floor(eye)); CameraOffset = floor(eye)-eye;
        measured = vec4(lensVertex(point-eye), lensStage() ? (lensEditing() ? 2.0 : 1.0) : 0.0);
        gl_Position = vec4(0,0,0,1);
    })";
    auto src = source.str(); const char* code = src.c_str();
    GLuint vs=glCreateShader(GL_VERTEX_SHADER); glShaderSource(vs,1,&code,nullptr); glCompileShader(vs);
    char error[4096]{}; GLint ok;
    glGetShaderiv(vs, GL_COMPILE_STATUS, &ok);
    if (!ok) { glGetShaderInfoLog(vs,sizeof(error),nullptr,error); std::cerr << error; return 2; }
    GLuint prog=glCreateProgram(); glAttachShader(prog,vs);
    const char* name="measured"; glTransformFeedbackVaryings(prog,1,&name,GL_INTERLEAVED_ATTRIBS); glLinkProgram(prog);
    glGetProgramiv(prog,GL_LINK_STATUS,&ok);
    if (!ok) { glGetProgramInfoLog(prog,sizeof(error),nullptr,error); std::cerr << error; return 2; }
    glUseProgram(prog);
    struct Input { float x,y,z,px,py,pz; };
    struct Result { float x,y,z,mode; };
    std::vector<Input> inputs; std::vector<Result> expected;
    // Camera.tick halves the difference to the new entity eye height on every tick.
    // Both long holds and rapid reversals must preserve the same panel and cursor vertices.
    float eyeHeight=1.62f;
    bool editing=false;
    for (int duration : {18,18,1,2,3,1,6,5,20,20}) {
        editing=!editing;
        for(int t=0; t<duration; ++t) {
            float next=(eyeHeight+(editing ? 0.f : 1.62f))*0.5f;
            for(int sub=0;sub<=8;++sub) {
                float eyeY=511.3125f+(editing ? 0.f : -1.62f)+eyeHeight+(next-eyeHeight)*sub/8;
                for(float dy : {-0.035525f,0.035525f,1.5f}) {
                    inputs.push_back({2.1875f,eyeY,2.6875f+(editing?0.03125f:0.f),2.1875f,511.3125f+dy,4.1375f});
                    expected.push_back({0,dy,-1.45f,editing?2.f:1.f});
                }
            }
            eyeHeight=next;
        }
    }
    for(Input normal : {Input{2.1875f,64,2.71875f},Input{2.5f,511.3125f,2.6875f},Input{2.1875f,511.3125f,2.5f}}) {
        inputs.push_back(normal); expected.push_back({0,0,0,0});
    }
    GLuint fbo, color;
    glGenFramebuffers(1,&fbo); glBindFramebuffer(GL_FRAMEBUFFER,fbo);
    glGenRenderbuffers(1,&color); glBindRenderbuffer(GL_RENDERBUFFER,color);
    glRenderbufferStorage(GL_RENDERBUFFER,GL_RGBA8,1,1);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_RENDERBUFFER,color);
    GLuint vao,buf[2]; glGenVertexArrays(1,&vao); glBindVertexArray(vao); glGenBuffers(2,buf);
    glBindBuffer(GL_ARRAY_BUFFER,buf[0]); glBufferData(GL_ARRAY_BUFFER,inputs.size()*sizeof(Input),inputs.data(),GL_STATIC_DRAW);
    for (auto key : {"eye","point"}) {
        GLint a=glGetAttribLocation(prog,key); glEnableVertexAttribArray(a);
        glVertexAttribPointer(a,3,GL_FLOAT,GL_FALSE,sizeof(Input),key[0]=='e'?nullptr:(void*)(3*sizeof(float)));
    }
    std::vector<Result> got(inputs.size());
    glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER,buf[1]); glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER,got.size()*sizeof(Result),nullptr,GL_STREAM_READ);
    glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,buf[1]); glEnable(GL_RASTERIZER_DISCARD);
    glBeginTransformFeedback(GL_POINTS); glDrawArrays(GL_POINTS,0,inputs.size()); glEndTransformFeedback();
    glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER,0,got.size()*sizeof(Result),got.data());
    if (auto err=glGetError()) { std::cerr << "GL error " << err << '\n'; return 2; }
    int modeErrors=0, drift=0;
    for(size_t i=0;i<got.size();i++) {
        auto a=got[i], b=expected[i];
        if (a.mode!=b.mode) modeErrors++;
        if(b.mode && !(std::abs(a.x-b.x)<0.0001f && std::abs(a.y-b.y)<0.0001f && std::abs(a.z-b.z)<0.0001f)) drift++;
    }
    std::cout << got.size() << " samples; incorrect stage/editor flags=" << modeErrors << "; displaced vertices=" << drift << '\n';
    CGLSetCurrentContext(nullptr); CGLReleaseContext(ctx); CGLReleasePixelFormat(format);
    return modeErrors || drift;
}
