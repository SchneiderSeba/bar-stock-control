import http.cookiejar,json,urllib.request,urllib.error
BASE='http://127.0.0.1:8080/api'
def client():
    opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    actor=None
    def call(path,method='GET',body=None,expect=200,headers=None):
        nonlocal actor
        h=dict(headers or {})
        if actor is not None:h.setdefault("X-BarStock-Actor",str(actor))
        if method not in ('GET','HEAD'):
            csrf=call('/auth/csrf')
            h[csrf['headerName']]=csrf['token']
        data=json.dumps(body).encode() if body is not None else None
        if data is not None:h['Content-Type']='application/json'
        try:
            with opener.open(urllib.request.Request(BASE+path,data=data,headers=h,method=method),timeout=30) as r:
                code=r.status; raw=r.read()
        except urllib.error.HTTPError as e:code=e.code;raw=e.read()
        assert code==expect,(path,code,expect,raw[:500])
        out=json.loads(raw) if code<400 and raw and raw.startswith((b'{',b'[')) else raw
        if path=='/auth/login' and code==200:actor=out['id']
        return out
    return call
master=client()
master('/auth/login','POST',{'email':'master@example.invalid','password':'MasterTest12345'})
master('/auth/password','POST',{'currentPassword':'MasterTest12345','newPassword':'MasterNew12345'})
master('/suppliers',expect=403)
def create_company(name,email):
    return master('/master/companies','POST',{'name':name,'replyTo':email,'admin':{'name':name,'email':email,'password':'Temp123456789','role':'COMPANY_ADMIN'}})
legacy=next(x for x in master('/master/companies') if x['name']=='Legacy fixture')
assert master('/suppliers',headers={'X-BarStock-Company':str(legacy['id']),'X-BarStock-Support-Reason':'Verify restored legacy rows'})[0]['name']=='Legacy supplier'
a=create_company('Company A','a@example.invalid'); b=create_company('Company B','b@example.invalid')
def admin(email):
    c=client(); c('/auth/login','POST',{'email':email,'password':'Temp123456789'})
    c('/suppliers',expect=403)
    c('/auth/password','POST',{'currentPassword':'Temp123456789','newPassword':'New1234567890'})
    return c
ca=admin('a@example.invalid');cb=admin('b@example.invalid')
ca('/auth/register','POST',{'name':'fake','email':'someone@example.invalid','password':'Temp123456789'},expect=403)
ca('/master/companies',expect=403)
ca('/suppliers',headers={'X-BarStock-Actor':'999999'},expect=401)
sa=ca('/suppliers','POST',{'name':'Same supplier'},expect=201)
sb=cb('/suppliers','POST',{'name':'Same supplier'},expect=201)
assert sa['id']!=sb['id']
def product(supplier):
    return {'sku':'SKU-A','name':'Same product','category':'Beer','unit':'bottle','minimumStock':1,'sellingPrice':3,'supplierId':supplier,'active':True,'kegSizeLitres':None,'supplierSkus':[{'supplierId':supplier,'sku':'VENDOR-A'}],'volumeMl':330}
pa=ca('/products','POST',product(sa['id']),expect=201)
pb=cb('/products','POST',product(sb['id']),expect=201)
assert pa['id']!=pb['id']
cb('/products/'+str(pa['id']),expect=404)
cb('/products/'+str(pa['id'])+'/image',expect=404)
cb('/products/'+str(pa['id']),'PUT',product(sb['id']),expect=404)
ca('/suppliers/'+str(sb['id']),'PUT',{'name':'Forbidden'},expect=404)
assert [x['id'] for x in ca('/products')]==[pa['id']]
assert [x['id'] for x in cb('/products')]==[pb['id']]
assert [x['id'] for x in ca('/suppliers')]==[sa['id']]
assert [x['id'] for x in cb('/suppliers')]==[sb['id']]
ca('/suppliers',headers={'X-BarStock-Company':str(b['id'])},expect=403)
assert len(ca('/admin/users'))==1
assert len(cb('/admin/users'))==1
ca('/admin/users','POST',{'name':'Invalid','email':'invalid@example.invalid','password':'Temp123456789','role':'MASTER'},expect=400)
ha={'X-BarStock-Company':str(a['id']),'X-BarStock-Support-Reason':'CI verification'}
hb={'X-BarStock-Company':str(b['id']),'X-BarStock-Support-Reason':'CI verification'}
assert [x['id'] for x in master('/suppliers',headers=ha)]==[sa['id']]
assert [x['id'] for x in master('/suppliers',headers=hb)]==[sb['id']]
master('/suppliers/'+str(sa['id']),'PUT',{'name':'Changed by support'},headers=ha)
assert ca('/suppliers')[0]['name']=='Changed by support'
assert cb('/suppliers')[0]['name']=='Same supplier'
master('/master/companies/'+str(b['id'])+'/active','PUT',{'active':False})
cb('/suppliers',expect=403)
master('/master/companies/'+str(b['id'])+'/active','PUT',{'active':True})
assert cb('/suppliers')[0]['name']=='Same supplier'
h={'X-BarStock-Workspace':'demo'}
ca('/suppliers','POST',{'name':'Demo A'},headers=h,expect=201)
cb('/suppliers','POST',{'name':'Demo B'},headers=h,expect=201)
assert ca('/suppliers',headers=h)[0]['name']=='Demo A'
assert cb('/suppliers',headers=h)[0]['name']=='Demo B'
ca('/admin/test-data','DELETE')
assert ca('/suppliers',headers=h)==[]
assert cb('/suppliers',headers=h)[0]['name']=='Demo B'
assert ca('/suppliers')[0]['name']=='Changed by support'
print('Two-company HTTP isolation, master support, provisioning, suspension, demo reset: OK')
