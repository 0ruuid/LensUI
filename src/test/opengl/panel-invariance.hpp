// A QUADS batch may start at any base vertex. Rotating/reversing corner indices must
// never move the bottom bevel to another edge, nor flip the apparent light source.
static int testPanelBatches(GLuint program) {
    const float u = 4.f/(100*1.64f*.9f*.5625f);
    const float quad[4][3]={{65*u,23*u,4.f},{65*u,-23*u,4.f},{-65*u,-23*u,4.f},{-65*u,23*u,4.f}};
    const float view[]={-1,0,0,0,0,1,0,0,0,0,-1,0,0,0,0,1};
    glUniformMatrix4fv(glGetUniformLocation(program,"ModelViewMat"),1,GL_FALSE,view);
    glViewport(0,0,180,200);
    using Bytes=std::vector<unsigned char>;
    auto render = [&](int mode,int base,int direction) {
        std::vector<float> v(base*3,0.f);
        for(int i=0;i<4;++i) for(float f:quad[(i*direction+4)%4]) v.push_back(f);
        glBufferData(GL_ARRAY_BUFFER,v.size()*sizeof(float),v.data(),GL_STATIC_DRAW);
        glVertexAttrib4f(glGetAttribLocation(program,"Color"),.76,.76,.78,mode/255.f);
        glClear(GL_COLOR_BUFFER_BIT);
        glDrawArrays(GL_TRIANGLE_FAN,base,4);
        Bytes rgb(132*48*3);
        glReadPixels(24,76,132,48,GL_RGB,GL_UNSIGNED_BYTE,rgb.data());
        return rgb;
    };
    int diffs=0,frames=0;
    for(int mode:{255,161,162,163,164,165,167,226}) {
        auto ref=render(mode,0,1);
        for(int direction:{1,-1}) for(int base=0;base<4;base++) {
            auto rgb=render(mode,base,direction);
            for(size_t i=0;i<rgb.size();i+=3) diffs+=rgb[i]!=ref[i]||rgb[i+1]!=ref[i+1]||rgb[i+2]!=ref[i+2];
            ++frames;
        }
    }
    std::cout<<frames<<" panel permutations; "<<diffs<<" differing pixels\n";
    if(diffs!=0 || glGetError()!=GL_NO_ERROR) return 7;
    auto normal=render(255,0,1), hover=render(226,0,1), outline=render(167,0,1), pressed=render(163,0,1),disabled=render(164,0,1);
    auto at=[](const Bytes& rgb,int x,int y){return rgb[3*((46-y)*132+x+1)];};
    // Measure actual colors so an empty or uniformly filled render doesn't pass.
    if(!(at(normal,65,1)>at(normal,65,10) && at(normal,65,43)<at(normal,65,10)
           && at(normal,65,0)<50 && at(hover,65,0)>230 && at(outline,65,0)>230 && at(outline,65,10)==at(normal,65,10) && pressed!=normal && disabled!=normal)) return 8;
    return 0;
}
