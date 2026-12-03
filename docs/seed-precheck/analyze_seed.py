"""Planning pre-check (proposal 7.9): applies the planned migration rules to the unchanged legacy seed.

Run from anywhere: python3 docs/seed-precheck/analyze_seed.py > docs/seed-precheck/output.txt

Kept as planning evidence; it is not part of the build and not the migration. The Java utility under
com.workshop.loanservice.migration is authoritative. This script predates C15 (API text kept as stored) and
C16 (natural keys kept as stored): it reports padded or blank text as TRIMMED / BLANK_TO_NULL and finds
duplicates after trim and upper-case. The seed has no such values, so the result is the same.
"""
import pathlib
import re, datetime
from decimal import Decimal, InvalidOperation
from collections import Counter, defaultdict
R=str(pathlib.Path(__file__).resolve().parents[2]/'src'/'main'/'resources')+'/'
schema=open(R+'schema-legacy.sql').read(); data=open(R+'data-legacy.sql').read()
cols={}
for t,body in re.findall(r'CREATE TABLE (\w+) \((.*?)\n\);',schema,re.S):
    cols[t]=[l.split()[0] for l in body.split('\n') if l.strip() and not l.strip().startswith('--')]
def parse_vals(s):
    out=[];i=0
    while i<len(s):
        c=s[i]
        if c=="'":
            j=i+1;buf=''
            while True:
                if s[j]=="'" and j+1<len(s) and s[j+1]=="'": buf+="'";j+=2;continue
                if s[j]=="'": break
                buf+=s[j];j+=1
            out.append(buf);i=j+1
        elif s[i:i+4]=='NULL': out.append(None);i+=4
        else: i+=1
    return out
rows=defaultdict(list)
for t,v in re.findall(r'INSERT INTO (\w+) VALUES \((.*)\);',data):
    vals=parse_vals(v); assert len(vals)==len(cols[t]),(t,len(vals),len(cols[t]))
    rows[t].append(dict(zip(cols[t],vals)))
B,P,L,PM=rows['CDW_BORR_MSTR'],rows['CDW_LN_PROD'],rows['CDW_LN_ACCT'],rows['CDW_PMT_HIST']
issues=[];info=[]
def iss(cat,tbl,key,col,val,msg): issues.append((cat,tbl,key,col,val,msg))
def note(msg): info.append(msg)
def pdate(v):
    if v is None: return None
    if not re.fullmatch(r'\d{2}/\d{2}/\d{4}',v): raise ValueError
    return datetime.datetime.strptime(v,'%m/%d/%Y').date()
def pamt(v,p,s):
    if v is None: return None
    if not re.fullmatch(r'-?(\d{1,3}(,\d{3})+|\d+)(\.\d+)?',v): raise ValueError('format')
    d=Decimal(v.replace(',',''))
    sign,digits,exp=d.as_tuple()
    scale=max(0,-exp); intd=len(digits)-scale if len(digits)>scale else 0
    if scale>s: raise ValueError('scale')
    if intd>p-s: raise ValueError('precision')
    return d
def pint(v):
    if v is None: return None
    if not re.fullmatch(r'-?\d+',v): raise ValueError
    return int(v)
# modern spec: legacy col -> (kind, args, required, maxlen)
spec={
'CDW_BORR_MSTR':{'BORR_ID':('s',20,True),'BORR_FST_NM':('s',50,True),'BORR_LST_NM':('s',50,True),'BORR_MID_INIT':('s',1,False),'BORR_SSN_ENCR':('s',100,False),
 'BORR_DOB_DT':('d',None,False),'BORR_ADDR_LN1':('s',100,False),'BORR_ADDR_LN2':('s',100,False),'BORR_CTY_NM':('s',50,False),'BORR_ST_CD':('s',2,False),'BORR_ZIP_CD':('s',10,False),
 'BORR_PH_NBR':('s',15,False),'BORR_EMAIL_ADDR':('s',100,False),'BORR_CRDT_SCR':('i',None,False),'BORR_EMP_STAT':('s',20,False),'BORR_ANN_INCM':('a',(12,2),False),
 'BORR_CRET_DT':('d',None,False),'BORR_UPDT_DT':('d',None,False),'BORR_STAT_CD':('c',{'ACT':'ACTIVE','INA':'INACTIVE'},False)},
'CDW_LN_PROD':{'PROD_CD':('s',10,True),'PROD_DESC_TXT':('s',200,True),'PROD_TYP_CD':('s',5,True),'PROD_TERM_MOS':('i',None,True),'PROD_RT_TYP':('c',{'FIXED':'FIXED','VARIABLE':'VARIABLE'},True),
 'PROD_MIN_AMT':('a',(12,2),False),'PROD_MAX_AMT':('a',(12,2),False),'PROD_STAT_CD':('c',{'ACT':True,'INA':False},False),'PROD_EFF_DT':('d',None,False),'PROD_EXP_DT':('d',None,False)},
'CDW_LN_ACCT':{'LN_ACCT_NBR':('s',20,True),'BORR_ID':('s',20,True),'PROD_CD':('s',10,True),'LN_ORIG_AMT':('a',(12,2),True),'LN_CURR_BAL':('a',(12,2),True),'LN_INT_RT':('a',(5,3),True),
 'LN_TERM_MOS':('i',None,True),'LN_PMT_AMT':('a',(10,2),True),'LN_ORIG_DT':('d',None,True),'LN_MAT_DT':('d',None,True),'LN_1ST_PMT_DT':('d',None,False),'LN_NXT_PMT_DT':('d',None,False),
 'LN_STAT_CD':('c',{'ACT':'ACTIVE','CLO':'CLOSED','DFT':'DEFAULT','FRB':'FORBEARANCE'},False),'LN_DLQ_DAYS':('i',None,False),'LN_ESCROW_BAL':('a',(10,2),False),'LN_LTV_PCT':('a',(5,2),False),
 'PROP_ADDR_LN1':('s',100,False),'PROP_CTY_NM':('s',50,False),'PROP_ST_CD':('s',2,False),'PROP_ZIP_CD':('s',10,False),
 'PROP_TYP_CD':('c',{'SFR':'Single Family Residence','CND':'Condominium','MFR':'Multi-Family Residence','TWN':'Townhouse'},False),'PROP_APRS_VAL':('a',(12,2),False),'LN_CRET_DT':('d',None,False),'LN_UPDT_DT':('d',None,False)},
'CDW_PMT_HIST':{'PMT_SEQ_NBR':('s',20,True),'LN_ACCT_NBR':('s',20,True),'PMT_DT':('d',None,True),'PMT_AMT':('a',(10,2),True),'PMT_PRIN_AMT':('a',(10,2),False),'PMT_INT_AMT':('a',(10,2),False),
 'PMT_ESCROW_AMT':('a',(10,2),False),'PMT_LATE_FEE':('a',(10,2),False),'PMT_TYP_CD':('c',{'REG':'REGULAR','EXT':'EXTRA','PRT':'PARTIAL','PRE':'PREPAYMENT'},True),
 'PMT_STAT_CD':('c',{'PST':'POSTED','REV':'REVERSED','NSF':'NSF','PND':'PENDING'},True),'PMT_RECV_DT':('d',None,False),'PMT_PROC_DT':('d',None,False),'PMT_CRET_DT':('d',None,False),'PMT_UPDT_DT':('d',None,False)}}
dropped={'CDW_BORR_MSTR':['BORR_REC_TYP'],'CDW_LN_ACCT':['BORR_FST_NM','BORR_LST_NM','BORR_SSN_LST4'],'CDW_LN_PROD':[],'CDW_PMT_HIST':[]}
pk={'CDW_BORR_MSTR':'BORR_ID','CDW_LN_PROD':'PROD_CD','CDW_LN_ACCT':'LN_ACCT_NBR','CDW_PMT_HIST':'PMT_SEQ_NBR'}
conv=defaultdict(dict); rejected=set(); changes=Counter()
for t,sp in spec.items():
    unmapped=set(cols[t])-set(sp)-set(dropped[t])
    if unmapped: iss('COVERAGE',t,'-',','.join(unmapped),'','legacy column not mapped')
    for r in rows[t]:
        k=r[pk[t]]; out={}
        for c,(kind,arg,req) in sp.items():
            v=r[c]
            if v is not None and v!=v.strip(): iss('TRIMMED',t,k,c,v,'leading/trailing whitespace'); v=v.strip(); changes['TRIMMED']+=1
            if v is not None and v=='': v=None; changes['BLANK_TO_NULL']+=1; iss('BLANK_TO_NULL',t,k,c,'', 'blank -> NULL')
            if v is None:
                if req: iss('REJECTED',t,k,c,None,'required value missing'); rejected.add((t,k))
                out[c]=None; continue
            try:
                if kind=='s':
                    if len(v)>arg: raise ValueError(f'length {len(v)} > {arg}')
                    out[c]=v
                elif kind=='d': out[c]=pdate(v)
                elif kind=='a': out[c]=pamt(v,*arg)
                elif kind=='i': out[c]=pint(v)
                elif kind=='c':
                    if v not in arg: raise ValueError('unknown code')
                    out[c]=arg[v]
            except Exception as e:
                iss('REJECTED',t,k,c,v,f'parse failed: {e}'); rejected.add((t,k))
        conv[t][k]=out
# duplicates (natural keys, trimmed+case-insensitive)
for t,c in pk.items():
    cnt=Counter(r[c].strip().upper() for r in rows[t] if r[c])
    for k,n in cnt.items():
        if n>1: iss('DUPLICATE',t,k,c,n,'duplicate natural key')
for (t,c) in [('CDW_BORR_MSTR','BORR_EMAIL_ADDR')]:
    cnt=Counter((r[c] or '').lower() for r in rows[t])
    for k,n in cnt.items():
        if k and n>1: note(f'duplicate email {k} x{n} (not unique in modern, info only)')
# FKs
bids={r['BORR_ID'] for r in B}; pcs={r['PROD_CD'] for r in P}; lns={r['LN_ACCT_NBR'] for r in L}
for r in L:
    if r['BORR_ID'] not in bids: iss('REJECTED',"CDW_LN_ACCT",r['LN_ACCT_NBR'],'BORR_ID',r['BORR_ID'],'orphan borrower'); rejected.add(('CDW_LN_ACCT',r['LN_ACCT_NBR']))
    if r['PROD_CD'] not in pcs: iss('REJECTED',"CDW_LN_ACCT",r['LN_ACCT_NBR'],'PROD_CD',r['PROD_CD'],'orphan product'); rejected.add(('CDW_LN_ACCT',r['LN_ACCT_NBR']))
for r in PM:
    if r['LN_ACCT_NBR'] not in lns: iss('REJECTED',"CDW_PMT_HIST",r['PMT_SEQ_NBR'],'LN_ACCT_NBR',r['LN_ACCT_NBR'],'orphan loan')
# D4 denormalized names
bmap={r['BORR_ID']:r for r in B}
for r in L:
    b=bmap.get(r['BORR_ID'])
    if b and (r['BORR_FST_NM'],r['BORR_LST_NM'])!=(b['BORR_FST_NM'],b['BORR_LST_NM']): iss('D4_MISMATCH','CDW_LN_ACCT',r['LN_ACCT_NBR'],'BORR_*_NM',f"{r['BORR_FST_NM']} {r['BORR_LST_NM']}",'copied name differs from borrower')
# payment id derivation (DV2)
used=set(); derived=0
for r in PM:
    m=re.fullmatch(r'PMT-(\d+)',r['PMT_SEQ_NBR'])
    if not m: iss('ID_GENERATED','CDW_PMT_HIST',r['PMT_SEQ_NBR'],'PMT_SEQ_NBR',r['PMT_SEQ_NBR'],'NOT_NUMERIC'); continue
    n=int(m.group(1)); s=m.group(1)
    if n>2**63-1: iss('ID_GENERATED','CDW_PMT_HIST',r['PMT_SEQ_NBR'],'',s,'OUT_OF_RANGE'); continue
    if s!=str(n): iss('INFO','CDW_PMT_HIST',r['PMT_SEQ_NBR'],'',s,'leading zeros: id would not rebuild the string (payment_id keeps it)')
    if n in used: iss('ID_GENERATED','CDW_PMT_HIST',r['PMT_SEQ_NBR'],'',s,'ID_TAKEN'); continue
    used.add(n); derived+=1
note(f'DV2: {derived}/{len(PM)} payment ids derivable; max id {max(used)}; identity must restart at {max(used)+1} (I9)')
# business sanity (warnings, not migration errors)
warn=[]
C=conv
for k,p in C['CDW_PMT_HIST'].items():
    parts=[p[c] or Decimal(0) for c in ['PMT_PRIN_AMT','PMT_INT_AMT','PMT_ESCROW_AMT','PMT_LATE_FEE']]
    if p['PMT_AMT'] is not None and sum(parts)!=p['PMT_AMT']: warn.append(f"{k}: total {p['PMT_AMT']} != principal+interest+escrow+late fee {sum(parts)} (diff {sum(parts)-p['PMT_AMT']})")
    if p['PMT_RECV_DT'] and p['PMT_PROC_DT'] and p['PMT_RECV_DT']>p['PMT_PROC_DT']: warn.append(f"{k}: received after processed")
    if p['PMT_RECV_DT'] and p['PMT_DT'] and p['PMT_RECV_DT']>p['PMT_DT']: warn.append(f"{k}: received {p['PMT_RECV_DT']} after payment date {p['PMT_DT']}")
    if p['PMT_LATE_FEE'] and p['PMT_LATE_FEE']>0: warn.append(f"{k}: late fee {p['PMT_LATE_FEE']}")
prod={k:v for k,v in C['CDW_LN_PROD'].items()}
def addm(d,m):
    y=d.year+(d.month-1+m)//12; mo=(d.month-1+m)%12+1; return d.replace(year=y,month=mo)
for k,a in C['CDW_LN_ACCT'].items():
    pr=prod.get(a['PROD_CD'])
    if pr and pr['PROD_TERM_MOS']!=a['LN_TERM_MOS']: warn.append(f"{k}: loan term {a['LN_TERM_MOS']} != product term {pr['PROD_TERM_MOS']}")
    if pr and pr['PROD_MIN_AMT'] is not None and not (pr['PROD_MIN_AMT']<=a['LN_ORIG_AMT']<=pr['PROD_MAX_AMT']): warn.append(f"{k}: original amount {a['LN_ORIG_AMT']} outside product range {pr['PROD_MIN_AMT']}-{pr['PROD_MAX_AMT']}")
    if a['LN_ORIG_DT'] and a['LN_MAT_DT'] and addm(a['LN_ORIG_DT'],a['LN_TERM_MOS'])!=a['LN_MAT_DT']: warn.append(f"{k}: maturity {a['LN_MAT_DT']} != origination + term {addm(a['LN_ORIG_DT'],a['LN_TERM_MOS'])}")
    if a['LN_1ST_PMT_DT'] and a['LN_1ST_PMT_DT']<=a['LN_ORIG_DT']: warn.append(f"{k}: first payment not after origination")
    if a['LN_CURR_BAL']>a['LN_ORIG_AMT']: warn.append(f"{k}: balance above original")
    if a['PROP_APRS_VAL'] and a['LN_LTV_PCT'] is not None:
        ltv=(a['LN_ORIG_AMT']/a['PROP_APRS_VAL']*100).quantize(Decimal('0.1'))
        if abs(ltv-a['LN_LTV_PCT'])>Decimal('0.5'): warn.append(f"{k}: LTV {a['LN_LTV_PCT']} vs original/appraised {ltv}")
    if a['LN_DLQ_DAYS'] and a['LN_DLQ_DAYS']>0: warn.append(f"{k}: delinquency_days {a['LN_DLQ_DAYS']} with status {a['LN_STAT_CD']}")
    if a['LN_CRET_DT'] and a['LN_UPDT_DT'] and a['LN_CRET_DT']>a['LN_UPDT_DT']: warn.append(f"{k}: created after updated")
    # loan created vs origination
    if a['LN_CRET_DT'] and a['LN_CRET_DT']>a['LN_ORIG_DT']: warn.append(f"{k}: record created {a['LN_CRET_DT']} after origination {a['LN_ORIG_DT']}")
lnum={r['LN_ACCT_NBR']:r for r in L}
for k,a in C['CDW_LN_ACCT'].items():
    r=lnum[k]; b=bmap[r['BORR_ID']]
    if b['BORR_PH_NBR'] and r['BORR_SSN_LST4'] and not b['BORR_PH_NBR'].endswith(r['BORR_SSN_LST4']): pass
    if r['BORR_SSN_LST4'] and b['BORR_PH_NBR'] and b['BORR_PH_NBR'][-4:]==r['BORR_SSN_LST4']: warn.append(f"{k}: BORR_SSN_LST4 '{r['BORR_SSN_LST4']}' equals the last 4 digits of the borrower's phone number")
for k,b in C['CDW_BORR_MSTR'].items():
    if b['BORR_CRDT_SCR'] is not None and not 300<=b['BORR_CRDT_SCR']<=850: warn.append(f"{k}: credit score {b['BORR_CRDT_SCR']}")
    if b['BORR_CRET_DT']>b['BORR_UPDT_DT']: warn.append(f"{k}: created after updated")
# I1, I2, I3
I={}
I['I1']={t:(len(rows[t]),len(rows[t])-len([1 for (tt,_) in rejected if tt==t])) for t in rows}
tot=defaultdict(Decimal)
for t,sp in spec.items():
    for c,(kind,arg,req) in sp.items():
        if kind=='a': tot[f'{t}.{c}']=sum((v[c] or Decimal(0)) for v in C[t].values())
I['I2']=dict(tot)
I['I3']={f'{t}.{c}':Counter(r[c] for r in rows[t]) for t,sp in spec.items() for c,(kind,arg,req) in sp.items() if kind=='c'}
# ID1: amounts without decimals in DTO fields
dto_amt={'CDW_LN_ACCT':['LN_ORIG_AMT','LN_CURR_BAL','LN_INT_RT','LN_PMT_AMT'],'CDW_PMT_HIST':['PMT_AMT','PMT_PRIN_AMT','PMT_INT_AMT','PMT_ESCROW_AMT','PMT_LATE_FEE']}
id1=[]
for t,cs in dto_amt.items():
    for r in rows[t]:
        for c in cs:
            v=r[c]; legacy=Decimal(v.replace(',','')); scale=2 if c!='LN_INT_RT' else 3
            modern=legacy.quantize(Decimal(1).scaleb(-scale))
            if str(legacy)!=str(modern): id1.append((t,r[pk[t]],c,str(legacy),str(modern)))
# ID2 order
id2=[]
byloan=defaultdict(list)
for r in PM: byloan[r['LN_ACCT_NBR']].append(r)
for ln,ps in byloan.items():
    legacy=[p['PMT_SEQ_NBR'] for p in sorted(ps,key=lambda p:p['PMT_DT'],reverse=True)]
    modern=[p['PMT_SEQ_NBR'] for p in sorted(ps,key=lambda p:(pdate(p['PMT_DT']),p['PMT_SEQ_NBR']),reverse=True)]
    if legacy!=modern: id2.append((ln,legacy,modern))
    dates=[p['PMT_DT'] for p in ps]
    if len(set(dates))<len(dates): note(f'{ln}: payments share a date -> legacy order undefined')
print('== ISSUES (migration-relevant)'); [print(x) for x in issues] or print('none')
print('== CHANGES', dict(changes))
print('== INFO'); [print(x) for x in info]
print('== WARNINGS (data quality, not migration errors)'); [print(w) for w in warn]
print('== I1 legacy,modern', I['I1']); print('== I2'); [print(' ',k,v) for k,v in I['I2'].items()]
print('== I3'); [print(' ',k,dict(v)) for k,v in I['I3'].items()]
print('== ID1 scale-only differences:',len(id1)); [print(' ',x) for x in id1]
print('== ID2 order differences:',len(id2)); [print(' ',x) for x in id2]
print('== payment dates span', min(pdate(p['PMT_DT']) for p in PM), max(pdate(p['PMT_DT']) for p in PM))
