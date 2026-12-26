// Run inside cursor.cpp's offscreen context. The actual pause icon crosses the old
// per-vertex crosshair mask: count every sample, not just the center of the sprite.
static int testPauseMenu() {
    const std::string header=R"(#version 330
const vec2 ScreenSize=vec2(320,180);
const ivec3 CameraBlockPos=ivec3(0,511,0);
uniform vec3 CameraOffset;
const vec4 ColorModulator=vec4(1);
const mat4 ModelViewMat=mat4(1);
const mat4 ProjMat=mat4(2./320.,0,0,0,0,2./180.,0,0,0,0,1,0,0,0,0,1);
)";
    const std::string path="minecraft/shaders/core/position_tex_color.";
    GLuint program=glCreateProgram();
    glAttachShader(program,shader(GL_VERTEX_SHADER,header+body("lensui/shaders/include/stage.glsl")+body(path+"vsh")));
    glAttachShader(program,shader(GL_FRAGMENT_SHADER,header+body(path+"fsh")));
    glLinkProgram(program);
    GLint linked; glGetProgramiv(program,GL_LINK_STATUS,&linked);
    if(!linked) return 10;
    glUseProgram(program);
    glViewport(0,0,320,180);
    GLuint vao,buffer,tex,query;
    glGenVertexArrays(1,&vao);glBindVertexArray(vao);
    glGenBuffers(1,&buffer);glBindBuffer(GL_ARRAY_BUFFER,buffer);
    glGenTextures(1,&tex);glBindTexture(GL_TEXTURE_2D,tex);
    const unsigned char white[]={255,255,255,255};
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,1,1,0,GL_RGBA,GL_UNSIGNED_BYTE,white);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
    GLint pos=glGetAttribLocation(program,"Position");
    glEnableVertexAttribArray(pos);glVertexAttribPointer(pos,3,GL_FLOAT,GL_FALSE,0,nullptr);
    glVertexAttrib4f(glGetAttribLocation(program,"Color"),1,1,1,1);
    glGenQueries(1,&query);
    int checks=0;
    auto sprite=[&](int x,int y,int w,int h,bool visible) {
        for(int base=0;base<4;base++) {
            std::vector<float> v(base*3,0);
            for(int i=0;i<4;i++){
                v.push_back(x+(i>=2?w:0));v.push_back(y+((i==1||i==2)?h:0));v.push_back(0);
            }
            glBufferData(GL_ARRAY_BUFFER,v.size()*sizeof(float),v.data(),GL_STATIC_DRAW);
            glBeginQuery(GL_SAMPLES_PASSED,query);
            glDrawArrays(GL_TRIANGLE_FAN,base,4);
            glEndQuery(GL_SAMPLES_PASSED);
            GLuint pixels=0;glGetQueryObjectuiv(query,GL_QUERY_RESULT,&pixels);
            ++checks;
            if(pixels!=(visible?w*h:0)) {
                std::cerr<<"Unexpected coverage at "<<x<<","<<y<<": "<<pixels<<" pixels\n";
                return false;
            }
        }
        return true;
    };
    GLint camera=glGetUniformLocation(program,"CameraOffset");
    glUniform3f(camera,-.1875f,-.3125f,-.6875f);
    if(!sprite(-22,-15,20,20,true)||!sprite(-100,-51,200,20,true)||
       !sprite(-8,-7,15,15,false)||!sprite(-91,-90,182,22,false)||
       !sprite(-91,-66,182,5,false)||!sprite(7,-60,9,9,false))return 11;
    glUniform3f(camera,-.1875f,-.3125f,-.71875f);
    if(!sprite(-22,-15,20,20,false))return 12;
    glUniform3f(camera,0,0,0);
    if(!sprite(-8,-7,15,15,true)||!sprite(-91,-90,182,22,true))return 13;
    std::cout<<checks<<" pause menu/HUD sprite checks passed\n";
    return glGetError()==GL_NO_ERROR?0:14;
}
