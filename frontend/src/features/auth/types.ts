export type AccountRole = 'ADMIN' | 'USER'

export type CurrentUser = { id: string; username: string; role: AccountRole; meshColor?: string }
