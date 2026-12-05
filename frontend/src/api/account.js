import request from './request'
export const listAccountAudit = params => request.get('/admin/accounts/audit', { params })
export const listAccounts = params => request.get('/admin/accounts', { params })
export const createAccount = input => request.post('/admin/accounts', input)
export const updateAccount = (id, input) => request.put(`/admin/accounts/${id}`, input)
export const issueRecoveryCode = id => request.post(`/admin/accounts/${id}/recovery-code`, { confirmed: true })
