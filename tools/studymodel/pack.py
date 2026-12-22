"""يقسم ملف .litertlm إلى أجزاء أصغر من حد GitHub ويضعها في حزمة التطبيق: pack.py model.litertlm"""
import glob, hashlib, os, sys
SRC, DST, PART = sys.argv[1], os.path.join(os.path.dirname(__file__), '../../studymodel/src/main/assets/study'), 45 << 20
os.makedirs(DST, exist_ok=True)
for f in glob.glob(DST + '/*'): os.remove(f)
d = open(SRC, 'rb').read()
for i in range(0, len(d), PART): open(f'{DST}/model.{i // PART:02d}', 'wb').write(d[i:i + PART])
open(DST + '/version.txt', 'w').write(f'{hashlib.sha256(d).hexdigest()[:12]}-{len(d)}')
print(sorted(os.listdir(DST)), len(d))
