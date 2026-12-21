export const IMPORT_RESOURCE_TYPES = ['products', 'organizations', 'persons'] as const
export type ImportResourceType = (typeof IMPORT_RESOURCE_TYPES)[number]

export type ImportStatus = 'PENDING' | 'SUCCESS' | 'FAILED'

export interface ImportOperation {
  id: number
  status: ImportStatus
  username: string
  addedCount: number | null
  fileName: string | null
}

export interface ImportOperationsQuery {
  page: number
  size: number
}
