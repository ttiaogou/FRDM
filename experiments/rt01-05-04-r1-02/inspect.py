import hashlib, pathlib, subprocess, sys, tempfile, zipfile, struct
base=pathlib.Path(sys.argv[1])
expected={"arm64-v8a":183,"armeabi-v7a":40,"x86":3,"x86_64":62}
def inspect(path, prefix):
    print(f"FILE {path.name} bytes={path.stat().st_size} sha256={hashlib.sha256(path.read_bytes()).hexdigest()}")
    abis=set()
    with zipfile.ZipFile(path) as z:
        for i in z.infolist():
            parts=i.filename.split("/")
            if len(parts)!=3 or parts[0]!=prefix or not parts[2].endswith(".so"): continue
            abi=parts[1]; data=z.read(i)
            assert abi in expected and data[:4]==b"\x7fELF" and data[5]==1, i.filename
            bits=data[4]; machine=struct.unpack_from("<H",data,18)[0]
            assert machine==expected[abi] and bits==(2 if abi in ("arm64-v8a","x86_64") else 1), i.filename
            if parts[2]=="libsqlcipher.so": abis.add(abi)
            with tempfile.NamedTemporaryFile() as tmp:
                tmp.write(data); tmp.flush()
                lines=subprocess.check_output(["readelf","-lW",tmp.name],text=True)
            loads=[line.split() for line in lines.splitlines() if line.strip().startswith("LOAD ")]
            assert loads, i.filename
            aligns=[int(x[-1],16) for x in loads]
            aligned=all(a>=16384 and int(x[1],16)%a==int(x[2],16)%a for x,a in zip(loads,aligns))
            print(f"ELF {path.name} {i.filename} machine={machine} raw={i.file_size} zipped={i.compress_size} LOAD_align={aligns} 16K={aligned}")
            if abi in ("arm64-v8a","x86_64"): assert aligned, i.filename
    return abis
native=base/"native.apk"; cipher=base/"cipher.apk"
if len(sys.argv)>2 and sys.argv[2]=="native":
    assert not inspect(native,"lib")
    with zipfile.ZipFile(native) as z:
        assert not any(n.startswith("lib/") and n.endswith(".so") for n in z.namelist())
    sys.exit(0)
if len(sys.argv)>2 and sys.argv[2]=="aar":
    aars=[pathlib.Path(l.split(" ",3)[3]) for l in (base/"resolved.txt").read_text().splitlines() if l.startswith("RESOLVED cipherDebugRuntimeClasspath net.zetetic:sqlcipher-android:")]
    assert len(aars)==1 and aars[0].suffix==".aar", aars
    assert inspect(aars[0],"jni")==set(expected)
    with zipfile.ZipFile(aars[0]) as z:
        for name in z.namelist():
            if name.endswith("aar-metadata.properties"):
                print("AAR_METADATA "+z.read(name).decode())
    sys.exit(0)
assert not inspect(native,"lib")
with zipfile.ZipFile(native) as z:
    assert not any(i.startswith("lib/") and i.endswith(".so") for i in z.namelist())
assert inspect(cipher,"lib")==set(expected)
print(f"APK_DELTA_BYTES={cipher.stat().st_size-native.stat().st_size}")
print("RT01_STATIC_OK")
