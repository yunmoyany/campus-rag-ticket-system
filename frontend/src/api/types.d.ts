/** 字段只列前端依赖项；后端允许增加字段。ID 为数字或十进制字符串，请保持原值。 */
export type Id = number | string
export type TicketStatus = 'PENDING' | 'PROCESSING' | 'RESOLVED'
export interface TicketPageQuery { page?: number; size?: number; status?: TicketStatus; keyword?: string }
export interface TicketPage { records: Ticket[]; total: number; page: number; size: number; counts: Record<TicketStatus, number> }
export type DocumentStatus = 'PENDING' | 'PARSING' | 'EMBEDDING' | 'READY' | 'FAILED' | 'STALE'
export interface ApiResult<T> { code: number; msg: string; data: T }
export interface AuthInfo { demo: boolean; localEmbedding: boolean; name: string }
export interface UserProfile { id: Id; username: string; realName: string; role: 'STUDENT' | 'ADMIN' }
export interface LoginInput { username: string; password: string; remember?: boolean }
export interface Reference { chunkId: Id; docName: string; page?: number | null; preview: string }
export interface AnswerResult {
  messageId: Id; sessionId: Id; answer: string; references: Reference[]
  fallback: boolean; demo: boolean; latencyMs: number; topScore?: number
  fallbackReason?: 'NO_MATCH' | 'INSUFFICIENT_CONTENT' | 'MODEL_UNAVAILABLE' | 'INVALID_CITATION' | null; modelInvoked?: boolean
}
export interface StreamOptions {
  signal?: AbortSignal
  onReferences?: (references: Reference[]) => void
  onToken?: (delta: string) => void
}
export type CreateTicketInput = { title: string; content: string; messageId?: never } | { messageId: Id; title?: never; content?: never }
export interface ReplyInput { content: string; resolve: boolean }
export interface DepositInput { title: string; content: string; confirmed: true }
export interface Ticket {
  id: Id; ticketNo: string; title: string; content: string; status: TicketStatus
  sessionId?: Id | null; contextJson?: string | null; createTime: string
}
export interface TicketRecord {
  id: Id; action: 'CREATE' | 'ASSIGN' | 'REPLY' | 'RESOLVE' | 'DEPOSIT'
  content: string; createTime: string
}
export interface TicketDetail { ticket: Ticket; records: TicketRecord[]; knowledge: Pick<KnowledgeDocument, 'id' | 'status'> | null }
export interface KnowledgeDocument {
  id: Id; fileName: string; fileType: 'TXT' | 'PDF'; status: DocumentStatus
  sourceType: 'UPLOAD' | 'TICKET'; charCount: number | null; chunkCount: number | null
  errorMsg?: string | null; uploadTime: string
}
export interface DocumentChunk { id: Id; content: string; pageNo?: number | null }
export type RetrievalStrategy = 'VECTOR' | 'KEYWORD' | 'HYBRID' | 'BM25_RRF'
export interface SearchTestInput { question: string; strategy: RetrievalStrategy; topK?: number }
export interface SearchTestResult { strategy: RetrievalStrategy; topK: number; results: { chunkId: Id; docName: string; content: string; score: number }[] }
export interface EvaluationInput { strategy: RetrievalStrategy; topK?: number; cases: { question: string; expectedChunkId: Id }[] }
export interface EvaluationHit { question: string; expectedChunkId: Id; hitRank: number; hitChunkIds: Id[]; top1Score: number; latencyMs: number }
export interface EvaluationResult { strategy: RetrievalStrategy; topK: number; total: number; hits: EvaluationHit[]; metrics: { top1Rate: number; top3Rate: number | null; mrr: number; avgLatency: number } }
export interface EvaluationStats { total: number; strategies: { strategy: RetrievalStrategy; sampleCnt: number; top1Rate: number; top3Rate: number; mrr: number; avgLatency: number }[] }
export interface AccountAudit { id: Id; operatorId: Id; userId: Id; action: string; oldRole: string | null; newRole: string | null; oldStatus: number | null; newStatus: number | null; createTime: string }
export interface SystemStatus {
  demo: boolean; localEmbedding: boolean; database: string; readyDocuments: number; staleDocuments: number
  chat: { model: string; host: string }
  embedding: { model: string; host: string; dimension: number }
}
export interface ModelCheckResult {
  demo: boolean; embeddingOk: boolean; chatOk: boolean; message?: string
  embeddingMessage?: string; chatMessage?: string; dimension?: number
  embeddingLatencyMs?: number; chatLatencyMs?: number
}
