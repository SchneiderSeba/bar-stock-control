import {test} from 'node:test'
import assert from 'node:assert/strict'
import {canProvisionEmailAccount,splitCreationResponse} from '../src/employeeAccountCreation.ts'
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
