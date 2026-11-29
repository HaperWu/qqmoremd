#!/usr/bin/env python3
"""像素直方图对比工具：python3 tools/pnghist.py 旧图.png 新图.png

输出两张图的像素变化率与各自的主要颜色分布，用于验证换肤效果。
依赖：仅标准库（zlib/struct），无需 Pillow。
"""
import struct,zlib,collections,sys
def read_png(p):
    d=open(p,'rb').read(); i=8; idat=b''; w=h=bd=ct=0
    while i<len(d):
        ln=struct.unpack('>I',d[i:i+4])[0]; typ=d[i+4:i+8]; data=d[i+8:i+8+ln]; i+=12+ln
        if typ==b'IHDR': w,h,bd,ct=struct.unpack('>IIBB',data[:10])
        elif typ==b'IDAT': idat+=data
        elif typ==b'IEND': break
    raw=zlib.decompress(idat); ch={0:1,2:3,3:1,4:2,6:4}[ct]; stride=w*ch
    out=bytearray(); prev=bytearray(stride); pos=0
    for y in range(h):
        f=raw[pos]; pos+=1
        line=bytearray(raw[pos:pos+stride]); pos+=stride
        if f==1:
            for x in range(ch,stride): line[x]=(line[x]+line[x-ch])&255
        elif f==2:
            for x in range(stride): line[x]=(line[x]+prev[x])&255
        elif f==3:
            for x in range(stride):
                a=line[x-ch] if x>=ch else 0
                line[x]=(line[x]+((a+prev[x])>>1))&255
        elif f==4:
            for x in range(stride):
                a=line[x-ch] if x>=ch else 0
                b=prev[x]; c=prev[x-ch] if x>=ch else 0
                pp=a+b-c; pa=abs(pp-a); pb=abs(pp-b); pc=abs(pp-c)
                pr=a if (pa<=pb and pa<=pc) else (b if pb<=pc else c)
                line[x]=(line[x]+pr)&255
        out+=line; prev=line
    return w,h,ch,bytes(out)
def hist(p):
    w,h,ch,px=read_png(p); c=collections.Counter()
    for y in range(0,h,2):
        for x in range(0,w,2):
            o=(y*w+x)*ch; c['#%02X%02X%02X'%(px[o],px[o+1],px[o+2])]+=1
    return c
a=hist(sys.argv[1]); b=hist(sys.argv[2])
tot=sum(b.values()); diff=sum(abs(a.get(k,0)-v) for k,v in b.items())
print('%s -> %s : changed %.2f%%'%(sys.argv[1],sys.argv[2],100.0*diff/tot))
for k,v in b.most_common(12): print('  %s %5.2f%% (was %5.2f%%)'%(k,100.0*v/tot,100.0*a.get(k,0)/tot))
