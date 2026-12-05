import request from './request'

/** 服务端分页与全量统计。@param {import('./types').TicketPageQuery} [params] @returns {Promise<import('./types').TicketPage>} */
export const pageTickets = (params = {}) => request.get('/ticket/page', { params })
/** @param {import('./types').Id} id @returns {Promise<import('./types').TicketDetail>} */
export const getTicket = id => request.get(`/ticket/${encodeURIComponent(id)}`)
/** @param {import('./types').CreateTicketInput} input @returns {Promise<import('./types').Ticket>} */
export const createTicket = input => request.post('/ticket', input)
/** @param {import('./types').Id} id @returns {Promise<import('./types').Ticket>} */
export const startTicket = id => request.post(`/ticket/admin/${encodeURIComponent(id)}/start`)
/** @param {import('./types').Id} id @param {import('./types').ReplyInput} input @returns {Promise<import('./types').Ticket>} */
export const replyTicket = (id, { content, resolve }) => request.post(`/ticket/admin/${encodeURIComponent(id)}/reply`, { content, resolve })
/** @param {import('./types').Id} id @param {import('./types').DepositInput} input @returns {Promise<import('./types').KnowledgeDocument>} */
export const depositTicket = (id, { title, content, confirmed }) => request.post(`/ticket/admin/${encodeURIComponent(id)}/deposit`, { title, content, confirmed })

/** 学生对已解决工单评价。@param {import('./types').Id} id @param {{rating:number, comment?:string}} input */
export const rateTicket = (id, input) => request.post(`/ticket/${encodeURIComponent(id)}/rate`, input)
