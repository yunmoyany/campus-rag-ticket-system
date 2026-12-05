import request from './request'

/** @param {{quiet?: boolean}} [options] @returns {Promise<import('./types').KnowledgeDocument[]>} */
export const listDocuments = (options = {}) => request.get('/kb/documents', { quiet: options.quiet })
/**
 * 浏览器自动设置 multipart boundary，勿手写 Content-Type。
 * @param {File} file
 * @param {'PUBLIC'|'OFFICE'|'CORE'} [visibility] 数据分级，默认公开
 * @param {{category?: string, site?: string}} [meta] 内容分类代码与来源单位
 * @returns {Promise<import('./types').KnowledgeDocument>}
 */
export function uploadDocument(file, visibility = 'PUBLIC', meta = {}) {
  const form = new FormData()
  form.append('file', file)
  form.append('visibility', visibility)
  if (meta.category) form.append('category', meta.category)
  if (meta.categoryId) form.append('categoryId', meta.categoryId)
  if (meta.site) form.append('site', meta.site)
  return request.post('/kb/upload', form)
}
/** 调整资料分级：PUBLIC 公开 / OFFICE 办公信息 / CORE 核心数据（不参与问答） */
export const setDocumentVisibility = (id, visibility) =>
  request.patch(`/kb/documents/${encodeURIComponent(id)}/visibility`, { visibility })
/** 同时设置分级、分类与来源单位 */
export const setDocumentMeta = (id, meta) =>
  request.patch(`/kb/documents/${encodeURIComponent(id)}/meta`, meta)
/** 归档或恢复资料（归档后从公开资料列表与问答检索中隐藏，保留历史留档） */
export const setDocumentArchive = (id, archived) =>
  request.patch(`/kb/documents/${encodeURIComponent(id)}/archive`, { archived })
/** 分级字典（后端为准，避免前后端漂移） */
export const getMetaOptions = () => request.get('/kb/meta-options')

/** 分类字典（可管理）：列表带每类文档数 */
export const listCategories = () => request.get('/kb/categories')
export const createCategory = body => request.post('/kb/categories', body)
export const updateCategory = (id, body) => request.put(`/kb/categories/${encodeURIComponent(id)}`, body)
/** 删除分类；分类下还有资料时必须传 reassignTo */
export const deleteCategory = (id, reassignTo) =>
  request.delete(`/kb/categories/${encodeURIComponent(id)}`, { params: reassignTo ? { reassignTo } : {} })
/** @param {import('./types').Id} id @returns {Promise<import('./types').DocumentChunk[]>} */
export const getDocumentChunks = id => request.get(`/kb/documents/${encodeURIComponent(id)}/chunks`)
/** 资料正文预览：读原文件，原文件缺失时回退切片拼接 */
export const getDocumentText = id => request.get(`/kb/documents/${encodeURIComponent(id)}/text`)
/** @param {import('./types').Id} id @returns {Promise<void>} */
export const deleteDocument = id => request.delete(`/kb/documents/${encodeURIComponent(id)}`)
/** @param {import('./types').Id} id @returns {Promise<void>} */
export const reindexDocument = id => request.post(`/kb/documents/${encodeURIComponent(id)}/reindex`)
/** 批量操作资料：SET_VISIBILITY / SET_META / REINDEX / DELETE */
export const batchDocuments = body => request.post('/kb/documents/batch', body)
export const searchKnowledge = body => request.post('/kb/search-test', body)
export const compareSearch = body => request.post('/kb/search-compare', body)
export const runEvaluation = body => request.post('/kb/eval/run', body, { timeout: 150000 })
export const evaluationStats = () => request.get('/kb/eval/stats')
export const evaluationLogs = params => request.get('/kb/eval/logs', { params })
export const answerEvaluation = batch => request.get('/kb/answer-eval', { params: { batch } })
export const addAnswerEvaluation = body => request.post('/kb/answer-eval', body)
export const deleteAnswerEvaluation = id => request.delete(`/kb/answer-eval/${encodeURIComponent(id)}`)
