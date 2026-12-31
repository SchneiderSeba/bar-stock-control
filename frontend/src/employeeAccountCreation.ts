import type {CreatedLaborEmployee,User} from './types'
export function canProvisionEmailAccount(user:Pick<User,'role'|'multiTenant'>,demo:boolean):boolean{
 return user.multiTenant===true&&user.role==='COMPANY_ADMIN'&&!demo
}
/** Remove the one-time secret from the ordinary employee object before any UI state or cache receives it. */
export function splitCreationResponse(response:CreatedLaborEmployee){
 const {temporaryCredentials,...employee}=response
 return {employee,credentials:temporaryCredentials}
}
