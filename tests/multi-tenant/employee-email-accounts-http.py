"""Synthetic, standalone multi-tenant HTTP regression; never log generated credentials."""
import http.cookiejar,json,urllib.request,urllib.error,os
from concurrent.futures import ThreadPoolExecutor
BASE=os.environ.get('BARSTOCK_TEST_HTTP','http://127.0.0.1:8080/api')
def client():
    opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()));actor=None
    def call(path,method='GET',body=None,expect=200,headers=None):
        nonlocal actor
        h=dict(headers or {})
        if actor is not None:h.setdefault('X-BarStock-Actor',str(actor))
        if method not in ('GET','HEAD'):
            csrf=call('/auth/csrf');h[csrf['headerName']]=csrf['token']
        data=json.dumps(body).encode() if body is not None else None
        if data is not None:h['Content-Type']='application/json'
        try:
            with opener.open(urllib.request.Request(BASE+path,data=data,headers=h,method=method),timeout=30) as r:
                code=r.status;raw=r.read();cache=r.headers.get('Cache-Control','')
        except urllib.error.HTTPError as e:code=e.code;raw=e.read();cache=e.headers.get('Cache-Control','')
        # Never put raw response text in an assertion: a successful creation contains a one-time credential.
        assert code in (expect if isinstance(expect,tuple) else (expect,)),(path,code,expect)
        out=json.loads(raw) if code<400 and raw.startswith((b'{',b'[')) else None
        if path=='/auth/login' and code==200:actor=out['id']
        if (path=='/general/employees' and method=='POST' and code==201) or (path.endswith('/account/email') and code==200):assert 'no-store' in cache
        return out
    return call
def login(c,email,password,expect=200):return c('/auth/login','POST',{'email':email,'password':password},expect=expect)
def change(c,old,new):c('/auth/password','POST',{'currentPassword':old,'newPassword':new})
master=client();login(master,'master@example.invalid','MasterTest12345');change(master,'MasterTest12345','MasterChanged12345')
def company(name,email):
    company=master('/master/companies','POST',{'name':name,'replyTo':email,'admin':{'name':name,'email':email,'password':'AdminTemp12345','role':'COMPANY_ADMIN'}})
    c=client();login(c,email,'AdminTemp12345');change(c,'AdminTemp12345','AdminFinal12345');return c,company['id']
ca,aid=company('Email account test A','email-admin-a@example.invalid');cb,bid=company('Email account test B','email-admin-b@example.invalid')
def body(name,email,sector='FLOOR',team='FLOOR',active=True):return {'name':name,'email':email,'sector':sector,'team':team,'position':'Waiter','active':active}
def create(c,p,expect=201,headers=None):return c('/general/employees','POST',p,expect=expect,headers=headers)
def account(c,employee):return c('/admin/employees/'+str(employee['id'])+'/account')
def counts(c):return len(c('/general/employees')),len(c('/admin/users'))
waiter=create(ca,body('Synthetic waiter','  Waiter-Email@Example.Invalid  '));credential=waiter['temporaryCredentials']
assert waiter['email']=='waiter-email@example.invalid' and credential['login']==waiter['email'] and waiter['userId']==credential['accountId']
assert credential['role']=='EMPLOYEE' and credential['active'] and len(credential['temporaryPassword'])>=24
assert account(ca,waiter)['login']==credential['login']
assert 'temporaryCredentials' not in ca('/general/employees/'+str(waiter['id']))
assert 'temporaryCredentials' not in ca('/general/employees')[0]
assert all('passwordHash' not in x and 'temporaryPassword' not in x for x in ca('/admin/users'))
user=client();login(user,credential['login'],credential['temporaryPassword']);user('/employee/me',expect=403);change(user,credential['temporaryPassword'],'WaiterFinal12345');assert user('/employee/me')['name']=='Synthetic waiter';user('/products',expect=403)
manager=create(ca,body('Synthetic manager','manager-email@example.invalid','MANAGERS','KITCHEN'));m=manager['temporaryCredentials'];assert m['role']=='COMPANY_ADMIN' and m['temporaryPassword']!=credential['temporaryPassword']
manager_session=client();login(manager_session,m['login'],m['temporaryPassword']);manager_session('/products',expect=403);change(manager_session,m['temporaryPassword'],'ManagerFinal12345');manager_session('/products')
# Tip team is not an access boundary and changing email/sector on an ordinary account never auto-escalates.
p=body('Synthetic waiter','changed-contact@example.invalid','MANAGERS','FLOOR');ca('/general/employees/'+str(waiter['id']),'PUT',p);assert account(ca,waiter)['login']==credential['login'] and account(ca,waiter)['role']=='EMPLOYEE'
ca('/general/employees/'+str(manager['id']),'PUT',body('Synthetic manager','manager-email@example.invalid','MANAGERS','FLOOR'));assert account(ca,manager)['role']=='COMPANY_ADMIN'
ca('/general/employees/'+str(manager['id']),'PUT',body('Synthetic manager','manager-email@example.invalid','FLOOR','FLOOR'),expect=409)
inactive=create(ca,body('Synthetic cook','inactive-email@example.invalid','KITCHEN','KITCHEN',False));assert not inactive['temporaryCredentials']['active'];login(client(),'inactive-email@example.invalid',inactive['temporaryCredentials']['temporaryPassword'],401)
placeholder=create(ca,body('Synthetic placeholder',''));assert 'temporaryCredentials' not in placeholder and account(ca,placeholder)['placeholder'] and not account(ca,placeholder)['active']
assert account(ca,placeholder)['login'].startswith('employee-')
for c in [ca,cb]:
    before=counts(c);create(c,body('Duplicate record','WAITER-EMAIL@EXAMPLE.INVALID'),409);assert counts(c)==before
login(client(),credential['login'],'WaiterFinal12345') # retry did not reset the identity
ordinary=ca('/admin/users','POST',{'name':'Ordinary fixture','email':'ordinary-email@example.invalid','password':'OrdinaryTemp12345','role':'USER'});low=client();login(low,ordinary['email'],'OrdinaryTemp12345');change(low,'OrdinaryTemp12345','OrdinaryFinal12345')
before=counts(ca);create(low,body('Denied user','denied-user@example.invalid','MANAGERS'),403)
create(master,body('Denied master','denied-master@example.invalid','MANAGERS'),403,{'X-BarStock-Company':str(aid),'X-BarStock-Support-Reason':'Synthetic regression'})
create(ca,body('Denied demo','denied-demo@example.invalid','MANAGERS'),403,{'X-BarStock-Workspace':'demo'});assert counts(ca)==before
# The database's global uniqueness index is the final cross-company concurrency guard.
before_a,before_b=counts(ca),counts(cb)
with ThreadPoolExecutor(max_workers=2) as pool:
    jobs=[pool.submit(create,c,body('Race fixture','race-employee@example.invalid'),(201,409)) for c in [ca,cb]]
    outcomes=[j.result() for j in jobs]
assert sum(x is not None for x in outcomes)==1
assert sum(counts(c)[0] for c in [ca,cb])==before_a[0]+before_b[0]+1
assert sum(counts(c)[1] for c in [ca,cb])==before_a[1]+before_b[1]+1
print('Email-account creation, role, first login, no leakage on reads, collision and authorization regressions PASS')

# Explicit identity changes preserve credentials and role, including after a separate contact edit.
def email_change(c,e,new_email,activate=None,expect=200,headers=None,overrides=None):
    a=account(c,e);profile=c('/general/employees/'+str(e['id']))
    data={'accountId':a['id'],'expectedLogin':a['login'],'expectedContactEmail':profile.get('email'),
          'expectedPlaceholder':a['placeholder'],'expectedManagementEligible':a['managementEligible'],
          'expectedEmployeeActive':profile['active'],'email':new_email,'active':activate,
          'confirmed':True,'reason':'Verified synthetic identity'}
    data.update(overrides or {})
    return c('/admin/employees/'+str(e['id'])+'/account/email','PUT',data,expect=expect,headers=headers)
def profile(c,e):return c('/general/employees/'+str(e['id']))
old_login=credential['login'];old_employee_id=waiter['id'];old_account_id=waiter['userId']
email_change(ca,waiter,'ordinary-email@example.invalid',expect=409)
email_change(ca,waiter,'email-admin-b@example.invalid',expect=409)
email_change(ca,waiter,'fresh-account-email@example.invalid',expect=409,overrides={'expectedContactEmail':'stale@example.invalid'})
email_change(ca,waiter,'fresh-account-email@example.invalid',expect=400,overrides={'confirmed':False})
assert profile(ca,waiter)['email']=='changed-contact@example.invalid'
assert account(ca,waiter)['login']==old_login
# An untouched cookie must stay invalid even if the old login is assigned again and the generation matches.
old_cookie=client();login(old_cookie,old_login,'WaiterFinal12345')
renamed=email_change(ca,waiter,'  FRESH-ACCOUNT-EMAIL@Example.Invalid  ')
assert renamed['account']['id']==old_account_id and renamed['account']['role']=='EMPLOYEE'
assert renamed['account']['active'] and not renamed['account']['mustChangePassword'] and 'temporaryCredentials' not in renamed
assert renamed['contactEmail']=='fresh-account-email@example.invalid' and profile(ca,waiter)['email']==renamed['contactEmail']
assert profile(ca,waiter)['id']==old_employee_id and profile(ca,waiter)['userId']==old_account_id
login(client(),old_login,'WaiterFinal12345',401)
fresh=client();login(fresh,renamed['contactEmail'],'WaiterFinal12345');assert fresh('/employee/me')['id']==old_employee_id
user('/auth/me',expect=401)
recycled=create(cb,body('Recycled login fixture',old_login));recycled_cred=recycled['temporaryCredentials']
recycled_user=client();login(recycled_user,old_login,recycled_cred['temporaryPassword']);change(recycled_user,recycled_cred['temporaryPassword'],'RecycledFinal12345')
assert recycled_user('/employee/me')['id']==recycled['id']
old_cookie('/auth/me',expect=401)
# Access provisioning reuses the disabled placeholder rather than creating another account.
before=counts(ca);ca('/general/employees/'+str(placeholder['id']),'PUT',body('Synthetic placeholder','manual-contact@example.invalid'))
p=account(ca,placeholder)
issued=email_change(ca,placeholder,'manual-contact@example.invalid',True);t=issued['temporaryCredentials']
assert issued['account']['id']==p['id']==t['accountId'] and t['role']=='EMPLOYEE' and t['active']
assert account(ca,placeholder)['placeholder'] is False and counts(ca)==before
assert 'temporaryCredentials' not in profile(ca,placeholder)
pending_user=client();login(pending_user,t['login'],t['temporaryPassword']);pending_user('/employee/me',expect=403)
change(pending_user,t['temporaryPassword'],'PendingFinal12345');assert pending_user('/employee/me')['id']==placeholder['id']
email_change(ca,placeholder,'other@example.invalid',True,expect=400)
# No cross-company account reads/mutations, master support cannot issue this login, and demo/ordinary users are denied.
path='/admin/employees/'+str(placeholder['id'])+'/account/email'
arbitrary={'accountId':p['id'],'expectedLogin':t['login'],'expectedContactEmail':t['login'],
    'expectedPlaceholder':False,'expectedManagementEligible':False,'expectedEmployeeActive':True,
    'email':'never-mutated@example.invalid','active':None,'confirmed':True,'reason':'Synthetic rejected transition'}
cb(path,'PUT',arbitrary,expect=404)
low(path,'PUT',arbitrary,expect=403)
ca(path,'PUT',arbitrary,expect=403,headers={'X-BarStock-Workspace':'demo'})
master(path,'PUT',arbitrary,expect=403,headers={'X-BarStock-Company':str(aid),'X-BarStock-Support-Reason':'Synthetic regression'})
# Two companies try to rename different accounts to the same address. Exactly one profile + login pair may commit.
r1=create(ca,body('Rename racer A','race-rename-a@example.invalid'))
r2=create(cb,body('Rename racer B','race-rename-b@example.invalid'))
with ThreadPoolExecutor(max_workers=2) as pool:
    jobs=[pool.submit(email_change,c,e,'race-rename-target@example.invalid',None,(200,409)) for c,e in [(ca,r1),(cb,r2)]]
    outcomes=[j.result() for j in jobs]
assert sum(x is not None for x in outcomes)==1
for i,(c,e) in enumerate([(ca,r1),(cb,r2)]):
    expected='race-rename-target@example.invalid' if outcomes[i] else e['email']
    assert profile(c,e)['email']==expected and account(c,e)['login']==expected
print('Explicit email changes, placeholder activation, immutable session identity, stale snapshots, isolation and cross-company race PASS')
