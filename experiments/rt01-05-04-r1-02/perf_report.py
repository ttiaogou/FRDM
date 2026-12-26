import csv, pathlib, sys, math, collections, statistics
p=pathlib.Path(sys.argv[1])
engines=("native","cipher")
caps=(0,500,1000,2000,5000,10000)
ops=("insert","read30","task_message","unknown","receipt_ledger","cleanup","mixed")
groups=collections.defaultdict(list)
meta=collections.defaultdict(list)
def q(xs,pct):
    return sorted(xs)[math.ceil(len(xs)*pct)-1]
def stats(xs):
    return [len(xs),statistics.mean(xs)/1e6,q(xs,.5)/1e6,q(xs,.95)/1e6,q(xs,.99)/1e6,max(xs)/1e6]
for engine in engines:
    for rep in (1,2,3):
        rows=list(csv.DictReader((p/f"{engine}-{rep}-samples.csv").open()))
        seen=set()
        for r in rows:
            assert int(r["repeat"])==rep and int(r["ns"])>=0,r
            cap=int(r["capacity"]);phase=r["phase"];op=r["operation"];i=int(r["iteration"])
            unique=(cap,phase,op,i)
            assert unique not in seen,unique
            seen.add(unique)
            groups[engine,cap,phase,op].append(int(r["ns"]))
        for cap in caps:
            for phase,n in (("steady",200),("sustained",1000 if cap==10000 else 0)):
                for op in ops:
                    assert sum((cap,phase,op,i) in seen for i in range(n))==n,(engine,rep,cap,phase,op)
            for phase,op in (("init","keygen"),("init","open"),("init","configure_schema"),("init","seed"),("verify","reopen"),("verify","integrity")):
                assert (cap,phase,op,0) in seen,(engine,rep,cap,op)
        assert (-1,"init","load",0) in seen
        for r in csv.DictReader((p/f"{engine}-{rep}-metrics.csv").open()):
            assert int(r["repeat"])==rep and int(r["history_rows"])==int(r["capacity"]),r
            meta[engine,int(r["capacity"]),r["phase"],r["point"]].append(r)
        assert len(rows)==6*(200*7+6)+1000*7+1,len(rows)
with (p/"perf-summary.csv").open("w") as f:
    writer=csv.writer(f);writer.writerow(["engine","capacity","phase","operation","n","mean_ms","p50_ms","p95_ms","p99_ms","max_ms"])
    for key,xs in sorted(groups.items()):
        writer.writerow([*key,*stats(xs)])
print("engine,capacity,phase,operation,n,mean_ms,p50_ms,p95_ms,p99_ms,max_ms")
for cap in caps:
    for phase in ("steady","sustained") if cap==10000 else ("steady",):
        for op in ops:
            a=stats(groups["native",cap,phase,op]);b=stats(groups["cipher",cap,phase,op])
            for e,x in zip(engines,(a,b)):
                print(f"{e},{cap},{phase},{op},{x[0]},"+",".join(f"{v:.4f}" for v in x[1:]))
            print(f"OVERHEAD {cap} {phase} {op} delta_p50_ms={b[2]-a[2]:.4f} ratio_p50={b[2]/a[2]:.3f}" if a[2]>0 else "OVERHEAD ratio undefined")
for cap in caps:
    for phase,op in (("init","open"),("verify","reopen"),("init","configure_schema"),("init","seed")):
        print("INIT_VERIFY",cap,phase,op,*[f"{e}:{stats(groups[e,cap,phase,op])[2]:.4f}" for e in engines])
for key,rs in sorted(meta.items()):
    assert len(rs)==3,key
    if key[3] not in ("start","end","seeded","reopened"):continue
    print("METRIC",*key,*[f"{field}={int(statistics.median(int(r[field]) for r in rs))}" for field in ("db_bytes","wal_bytes","java_heap_bytes","native_heap_bytes","pss_kib","elapsed_ns")])
print("RT01_PERF_REPORT_OK")
