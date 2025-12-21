from pathlib import Path
p=Path('output/extracted.txt')
if not p.exists():
    print('no file')
    exit(0)
lines=p.read_text(encoding='utf-8').splitlines()
for i,l in enumerate(lines):
    if l.strip().startswith('<!-- page:'):
        j=i+1
        while j < len(lines) and lines[j].strip()=="":
            j+=1
        if j < len(lines) and lines[j].strip().isdigit():
            print(f"{i+1}: {lines[i].strip()} -> {lines[j].strip()}")
