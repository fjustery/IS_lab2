import { IMPORT_RESOURCE_TYPES, type ImportResourceType } from '@/entities/import-operation'

const RESOURCE_LABELS: Record<ImportResourceType, string> = {
  products: 'продукты',
  organizations: 'организации',
  persons: 'персоны',
}

const isResourceType = (value: unknown): value is ImportResourceType =>
  IMPORT_RESOURCE_TYPES.some((type) => type === value)

export async function checkImportFile(file: File, expected: ImportResourceType): Promise<string | null> {
  let data: unknown
  try {
    data = JSON.parse((await file.text()).replace(/^\uFEFF/, ''))
  } catch {
    return null
  }

  if (typeof data !== 'object' || data === null || Array.isArray(data)) {
    return null
  }

  const { resourceType } = data as { resourceType?: unknown }
  if (isResourceType(resourceType) && resourceType !== expected) {
    return `Файл предназначен для другого типа данных: ${RESOURCE_LABELS[resourceType]}. Здесь можно загрузить только ${RESOURCE_LABELS[expected]}`
  }

  return null
}
