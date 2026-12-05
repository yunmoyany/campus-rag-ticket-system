import request from './request'

/** @returns {Promise<import('./types').AuthInfo>} */
export const getAuthInfo = () => request.get('/auth/info', { quiet: true })
/** @returns {Promise<import('./types').UserProfile>} */
export const getCurrentUser = () => request.get('/auth/me', { quiet: true })
/** @param {import('./types').LoginInput} input @returns {Promise<import('./types').UserProfile>} */
export const login = ({ username, password, remember }) => request.post('/auth/login', { username, password, remember })
/** @returns {Promise<void>} */
export const logout = () => request.post('/auth/logout')
/** @param {{oldPassword: string, newPassword: string}} input @returns {Promise<void>} */
export const changePassword = input => request.post('/auth/password', input)
export const registerAccount = input => request.post('/auth/register', input)
export const recoverPassword = input => request.post('/auth/recover', input)
export const generateRecoveryCode = password => request.post('/auth/recovery-code', { password })
