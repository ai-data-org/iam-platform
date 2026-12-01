/**
 * 功能权限码。
 *
 * 与 IAM 后端的 `PermissionCatalog` 一一对应。**写常量而不是到处拼裸字符串**：
 * 打错一个字母不会报错，只会表现为"这个按钮永远不出现"，而那种问题极难发现。
 *
 * 这里的标签与分组**不写在前端**——它们来自 `GET /iam/admin/permissions`，
 * 免得两边文案漂移。
 */
export const P = {
  // IAM 账号中心
  IAM_USERS: 'iam.users',
  IAM_USERS_WRITE: 'iam.users.write',
  IAM_USERS_ROLES: 'iam.users.roles',
  IAM_USERS_RESET_PASSWORD: 'iam.users.resetPassword',
  IAM_ORGS: 'iam.orgs',
  IAM_ORGS_WRITE: 'iam.orgs.write',
  IAM_ROLES: 'iam.roles',
  IAM_ROLES_WRITE: 'iam.roles.write',
  IAM_ROLES_PERMISSIONS: 'iam.roles.permissions',
  IAM_APPS: 'iam.apps',
  IAM_APPS_WRITE: 'iam.apps.write',
  IAM_APPS_DELETE: 'iam.apps.delete',
  IAM_PERMISSIONS_REVIEW: 'iam.permissions.review',
} as const

/*
 * **这里只放 IAM 自己的权限码。**
 *
 * 接入应用的权限码（如 ask.admin.datasources）由应用自己上报、IAM 审核后
 * 存进 iam_permission，前端从 `GET /iam/admin/permissions` 拿。
 * 曾经这里列过 4 个问数的常量——那是拆分期的遗留，且从来没人用：
 * 平台代码里出现某个应用的码，接第三个应用就要改前端。
 */

export type PermissionCode = (typeof P)[keyof typeof P]
