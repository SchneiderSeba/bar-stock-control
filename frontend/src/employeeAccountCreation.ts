import type {CreatedLaborEmployee,User} from './types'
export function canProvisionEmailAccount(user:Pick<User,'role'|'multiTenant'>,demo:boolean):boolean{
 return user.multiTenant===true&&user.role==='COMPANY_ADMIN'&&!demo
}
/** Remove the one-time secret from the ordinary employee object before any UI state or cache receives it. */
export function splitCreationResponse(response:CreatedLaborEmployee){
 const {temporaryCredentials,...employee}=response
 return {employee,credentials:temporaryCredentials}
}


// Explicit access-email changes use the snapshot already shown to the administrator.
// The profile edit endpoint intentionally never receives these identity fields.
export function emailAccountChangeBody(account:{id:number;login:string;placeholder:boolean;managementEligible:boolean},
 employee:{email?:string|null;active:boolean},email:string,activate:boolean,confirmed:boolean,reason:string){
 return {accountId:account.id,expectedLogin:account.login,expectedContactEmail:employee.email??null,
  expectedPlaceholder:account.placeholder,expectedManagementEligible:account.managementEligible,
  expectedEmployeeActive:employee.active,email:email.trim(),active:account.placeholder?activate:null,confirmed,reason}
}
