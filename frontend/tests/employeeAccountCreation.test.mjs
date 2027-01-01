import {test} from 'node:test'
import assert from 'node:assert/strict'
import {canProvisionEmailAccount,splitCreationResponse,emailAccountChangeBody} from '../src/employeeAccountCreation.ts'
test('email account creation is offered only to a company admin in a real tenant',()=>{
 assert.equal(canProvisionEmailAccount({role:'COMPANY_ADMIN',multiTenant:true},false),true)
 for(const role of ['MASTER','ADMIN','USER','EMPLOYEE'])assert.equal(canProvisionEmailAccount({role,multiTenant:true},false),false)
 assert.equal(canProvisionEmailAccount({role:'COMPANY_ADMIN',multiTenant:true},true),false)
 assert.equal(canProvisionEmailAccount({role:'COMPANY_ADMIN',multiTenant:false},false),false)
})
test('the create response strips the temporary credentials from ordinary employee data',()=>{
 const credentials={accountId:7,login:'fixture@example.invalid',role:'EMPLOYEE',active:true,temporaryPassword:'SyntheticPasswordFixture'};
 const result=splitCreationResponse({id:42,userId:7,name:'Synthetic employee',team:'FLOOR',active:true,temporaryCredentials:credentials});
 assert.equal(result.employee.id,42);assert.equal(result.employee.temporaryCredentials,undefined);assert.equal(result.credentials,credentials);
 assert.equal(JSON.stringify(result.employee).includes(credentials.temporaryPassword),false)
 assert.equal(splitCreationResponse({id:1,name:'No email',team:'FLOOR',active:true}).credentials,undefined)
})

test('email change carries the displayed identity and contact preconditions, not a role or password',()=>{
 const account={id:7,login:'old@example.invalid',placeholder:false,managementEligible:false}
 const employee={email:'contact@example.invalid',active:true}
 const body=emailAccountChangeBody(account,employee,' new@example.invalid ',true,true,'Verified identity')
 assert.deepEqual(body,{accountId:7,expectedLogin:'old@example.invalid',expectedContactEmail:'contact@example.invalid',
  expectedPlaceholder:false,expectedManagementEligible:false,expectedEmployeeActive:true,email:'new@example.invalid',
  active:null,confirmed:true,reason:'Verified identity'})
 const pending=emailAccountChangeBody({...account,placeholder:true,managementEligible:true},
  {active:false},'manager@example.invalid',false,true,'Verified identity')
 assert.equal(pending.expectedContactEmail,null);assert.equal(pending.active,false);assert.equal(pending.confirmed,true)
 assert.equal('role' in pending,false);assert.equal('temporaryPassword' in pending,false)
})
