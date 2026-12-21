import { createElement } from 'react'
import type { ImportOperation, ImportStatus } from '@/entities/import-operation'
import type { DataTableColumn } from '@/shared/ui'

const dash = '—'

const STATUS_LABELS: Record<ImportStatus, string> = {
  PENDING: 'В процессе',
  SUCCESS: 'Успешно',
  FAILED: 'Ошибка',
}

export const columns: DataTableColumn<ImportOperation>[] = [
  { id: 'id', title: 'ID', render: (operation) => operation.id },
  { id: 'status', title: 'Статус', render: (operation) => STATUS_LABELS[operation.status] },
  { id: 'username', title: 'Пользователь', render: (operation) => operation.username },
  {
    id: 'addedCount',
    title: 'Добавлено объектов',
    render: (operation) =>
      operation.status === 'SUCCESS' && operation.addedCount !== null ? operation.addedCount : dash,
  },
  {
    id: 'file',
    title: 'Файл',
    render: (operation) =>
      operation.status === 'SUCCESS' && operation.fileName
        ? createElement(
            'a',
            { href: `/api/import/${operation.id}/file`, download: operation.fileName },
            operation.fileName,
          )
        : dash,
  },
]
