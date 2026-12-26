// Off-screen regression. Compile the pack's sources, inject only Minecraft's uniforms,
// and drive the vertex stage with the actual 16x18 background corners and stamp values.
#define GL_SILENCE_DEPRECATION
#include <OpenGL/OpenGL.h>
#include <OpenGL/gl3.h>
#include <fstream>
#include <iostream>
#include <sstream>
#include <vector>
#include <cmath>
std::string body(const std::string &name) {
    std::ifstream in("pack/assets/"+name); if(!in) throw std::runtime_error(name);
    std::string line,out;
    while(std::getline(in,line)) if(line.find("#moj_import")!=0 && line.find("#version")!=0) out+=line+"\n";
    return out;
}
GLuint shader(GLenum kind,std::string source) {
    auto sh=glCreateShader(kind); auto ptr=source.c_str(); glShaderSource(sh,1,&ptr,nullptr); glCompileShader(sh);
    GLint ok; glGetShaderiv(sh,GL_COMPILE_STATUS,&ok);
    if(!ok){ char log[4096]{}; glGetShaderInfoLog(sh,4096,nullptr,log); throw std::runtime_error(log); }
    return sh;
}
#include "panel-invariance.hpp"
#include "pause-menu.hpp"
int main(){
    CGLPixelFormatAttribute a[]={kCGLPFAOpenGLProfile,(CGLPixelFormatAttribute)0x4100,(CGLPixelFormatAttribute)0};
    CGLPixelFormatObj fmt; GLint count; CGLContextObj ctx;
    if(CGLChoosePixelFormat(a,&fmt,&count)||!count||CGLCreateContext(fmt,nullptr,&ctx)||CGLSetCurrentContext(ctx))return 2;
    std::string header=R"(#version 330
#define IS_SEE_THROUGH
const vec2 ScreenSize=vec2(180,200);
const ivec3 CameraBlockPos=ivec3(0,511,0);
uniform vec3 CameraOffset;
const vec4 ColorModulator=vec4(1);
uniform mat4 ModelViewMat;
// Magnify the screen-space pointer to 9 samples per logical unit for inspection.
const mat4 ProjMat=mat4(1,0,0,0,0,1,0,0,0,0,0,-1,0,0,0,0);
)";
    // Link the text shader variants and the real background path with lightweight
    // stand-ins for Minecraft's imported light and fog functions.
    std::string imports=R"(
float fog_spherical_distance(vec3 p){return length(p);}
float fog_cylindrical_distance(vec3 p){return length(p);}
const float FogEnvironmentalStart=0.,FogEnvironmentalEnd=1.,FogRenderDistanceStart=1.,FogRenderDistanceEnd=2.;
const vec4 FogColor=vec4(1.);
vec4 apply_fog(vec4 c,float a,float b,float d,float e,float f,float g,vec4 h){return c;}
vec4 sample_lightmap(sampler2D tex,ivec2 uv){return vec4(1.);}
)";
    auto vertex=[](const std::string& name) {
        return body("lensui/shaders/include/stage.glsl")+
            (name=="text_background" ? body("lensui/shaders/include/clip.glsl") : "")+
            body("minecraft/shaders/core/"+name+".vsh");
    };
    auto fragment=[](const std::string& name) {
        return (name=="text_background" ? body("lensui/shaders/include/clip_test.glsl") : "")+
            body("minecraft/shaders/core/"+name+".fsh");
    };
    for(std::string name:{"text","text_background"}) {
        for(std::string flags:{"","#define IS_GUI\n","#define IS_SEE_THROUGH\n","#define IS_GRAYSCALE\n"}) {
            std::string prefix=header;
            prefix.replace(prefix.find("#define IS_SEE_THROUGH"),std::string("#define IS_SEE_THROUGH").size(),flags);
            auto p=glCreateProgram();
            glAttachShader(p,shader(GL_VERTEX_SHADER,prefix+imports+vertex(name)));
            glAttachShader(p,shader(GL_FRAGMENT_SHADER,prefix+imports+fragment(name)));
            glLinkProgram(p);GLint linked;glGetProgramiv(p,GL_LINK_STATUS,&linked);
            if(!linked){char error[4096]{};glGetProgramInfoLog(p,4096,nullptr,error);std::cerr<<error;return 6;}
            glDeleteProgram(p);
        }
    }
    std::cout<<"8 shader variants linked; ";
    auto prog=glCreateProgram(); auto vs=header+vertex("text_background");
    glAttachShader(prog,shader(GL_VERTEX_SHADER,vs));
    glAttachShader(prog,shader(GL_FRAGMENT_SHADER,header+fragment("text_background")));
    const char* varying="gl_Position";
    glTransformFeedbackVaryings(prog,1,&varying,GL_INTERLEAVED_ATTRIBS);
    glLinkProgram(prog); GLint ok;glGetProgramiv(prog,GL_LINK_STATUS,&ok); if(!ok)return 3;glUseProgram(prog);
    GLuint fbo,color,vao,buf;glGenFramebuffers(1,&fbo);glBindFramebuffer(GL_FRAMEBUFFER,fbo);
    glGenRenderbuffers(1,&color); glBindRenderbuffer(GL_RENDERBUFFER,color);glRenderbufferStorage(GL_RENDERBUFFER,GL_RGBA8,540,200);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_RENDERBUFFER,color);
    glGenVertexArrays(1,&vao);glBindVertexArray(vao);glGenBuffers(1,&buf);glBindBuffer(GL_ARRAY_BUFFER,buf);
    auto pos=glGetAttribLocation(prog,"Position");glEnableVertexAttribArray(pos);glVertexAttribPointer(pos,3,GL_FLOAT,GL_FALSE,0,nullptr);
    glClearColor(.095,.165,.21,1);glClear(GL_COLOR_BUFFER_BIT);glEnable(GL_BLEND);glBlendFunc(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA);
    // Check all four vertices with tiny source offsets. Drift must not grow
    // with distance to the center, even when crossing a screen boundary.
    GLuint samples;
    glGenBuffers(1,&samples);
    glBindBuffer(GL_TRANSFORM_FEEDBACK_BUFFER,samples);
    float corners[4][4];
    glBufferData(GL_TRANSFORM_FEEDBACK_BUFFER,sizeof(corners),nullptr,GL_STREAM_READ);
    glBindBufferBase(GL_TRANSFORM_FEEDBACK_BUFFER,0,samples);
    glEnable(GL_RASTERIZER_DISCARD);
    float worst=0.f;
    int checks=0;
    auto origin=glGetUniformLocation(prog,"CameraOffset");
    for(int gain=7;gain<=16;gain++) for(float scale:{.5f,.9f,1.06f,1.3f}) {
        glUniform3f(origin,-.1875f-(gain-10)/128.f-(scale-.9f)*.001f,-.3125f,-.6875f);
        float unit=1.45f*.0035f*scale;
        float verts[4][3];
        for(int i=0;i<4;i++){
            verts[i][0]=((i&1)?-8:8)*unit+.00006f;
            verts[i][1]=((i&2)?-9:9)*unit-.00006f;
            verts[i][2]=1.45f;
        }
        glBufferData(GL_ARRAY_BUFFER,sizeof(verts),verts,GL_STATIC_DRAW);
        glVertexAttrib4f(glGetAttribLocation(prog,"Color"),253/255.f,15/255.f,198/255.f,1);
        for(float t:{-1.1f,-.985f,-.1f,0.f,.002f,.1f,.985f,1.1f}) {
            float yaw=t*240.f/gain, pitch=-t*135.f/gain;
            float view[]={-1,0,0,0,0,1,tanf(pitch*.017453293f),0,-tanf(yaw*.017453293f),0,-1,0,0,0,0,1};
            glUniformMatrix4fv(glGetUniformLocation(prog,"ModelViewMat"),1,GL_FALSE,view);
            glBeginTransformFeedback(GL_POINTS);
            glDrawArrays(GL_POINTS,0,4);
            glEndTransformFeedback();
            glGetBufferSubData(GL_TRANSFORM_FEEDBACK_BUFFER,0,sizeof(corners),corners);
            for(int i=0;i<4;i++){
                float x=corners[i][0]/(unit*1.64f*.5625f)-((i&1)?8:-8);
                float y=-corners[i][1]/(unit*1.64f*.9f*.5625f)-((i&2)?9:-9);
                if(!std::isfinite(x)||!std::isfinite(y)) return 9;
                worst=fmaxf(worst,fabsf(x-fminf(239.99f,fmaxf(-240.f,t*240.f))));
                worst=fmaxf(worst,fabsf(y-fminf(134.99f,fmaxf(-135.f,-t*135.f))));
                checks++;
            }
        }
    }
    glDisable(GL_RASTERIZER_DISCARD);
    std::cout<<checks<<" cursor corners, maximum logical error "<<worst<<"\n";
    if(worst>.025f || glGetError()!=GL_NO_ERROR) return 9;
    glUniform3f(origin,-.1875f,-.3125f,-.6875f);
    if(int result=testPanelBatches(prog)) return result;
    glClear(GL_COLOR_BUFFER_BIT);
    for(int i=0;i<3;i++){
        float u=1.45f*.0035f*.9f;
        float quad[]={8*u,9*u,1.45f, 8*u,-9*u,1.45f, -8*u,-9*u,1.45f, -8*u,9*u,1.45f};
        glBufferData(GL_ARRAY_BUFFER,sizeof(quad),quad,GL_STATIC_DRAW);
        glVertexAttrib4f(glGetAttribLocation(prog,"Color"),253/255.f,15/255.f,(197+i)/255.f,1);
        float dx[]={5.5,0,1.5},dy[]={6.4,0,6.7};
        float view[]={-1,0,0,0,0,1,-tanf(dy[i]*.001745329f),0,tanf(dx[i]*.001745329f),0,-1,0,0,0,0,1};
        glUniformMatrix4fv(glGetUniformLocation(prog,"ModelViewMat"),1,GL_FALSE,view);
        int width=2*lroundf(9.f/(1.64f*.5625f*.0035f*.9f));
        int height=2*lroundf(width/1.8f);
        glViewport(180*i+90-width/2,100-height/2,width,height); glDrawArrays(GL_TRIANGLE_FAN,0,4);
    }
    std::vector<unsigned char> pixels(540*200*3);glReadPixels(0,0,540,200,GL_RGB,GL_UNSIGNED_BYTE,pixels.data());
    if(glGetError()!=GL_NO_ERROR)return 4;
    std::ofstream out("build/cursor.ppm",std::ios::binary);out<<"P6\n540 200\n255\n";
    int light[3]={};
    for(int y=199;y>=0;y--){for(int x=0;x<540;x++) if(pixels[3*(540*y+x)]>150)light[x/180]++;
        out.write((char*)pixels.data()+540*y*3,540*3);}
    for(int n:light){std::cout<<n<<" ";if(n<300 || n>13000)return 5;}std::cout<<"bright pixels\n";
    return testPauseMenu();
}
