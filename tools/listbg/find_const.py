import re,sys
path=sys.argv[1]; pat=re.compile(sys.argv[2]); cf=re.compile(sys.argv[3]) if len(sys.argv)>3 else None
cur=None
out=[]
with open(path,errors='replace') as f:
    for i,line in enumerate(f,1):
        m=re.match(r"^([0-9a-f]+):\s+\|\[[0-9a-f]+\]\s+(\S+)",line)
        if m: cur=m.group(2); continue
        if pat.search(line) and cur and (not cf or cf.search(cur)):
            out.append((i,cur,line.rstrip()))
for i,c,l in out[:80]:
    print(f"{i}\t{c}\n   {l}")
print("total",len(out))
