import request from './request'
export const getStatistics = (days = 7) => request.get('/admin/statistics', { params: { days } })
