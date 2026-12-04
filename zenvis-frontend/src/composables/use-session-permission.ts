import { reactive } from 'vue';

import { UserService } from '@/service/api';
import {
  getFeatures,
  getPermissionList,
  getUserInfo,
  setLoginSession,
  type LoginSessionPayload,
} from '@u/auth-session';

export type SessionPermissionItem = {
  code: string;
  name: string;
  route?: string;
  params?: string;
  superscript?: string;
  children?: SessionPermissionItem[];
};

export type SessionPermissionUser = {
  name?: string;
  email?: string;
  [key: string]: unknown;
};

type SessionPermissionState = {
  menus: SessionPermissionItem[];
  features?: string[];
  user: SessionPermissionUser;
  loaded: boolean;
};

const state = reactive<SessionPermissionState>({
  menus: (getPermissionList<SessionPermissionItem[]>() || []) as SessionPermissionItem[],
  features: getFeatures(),
  user: (getUserInfo<SessionPermissionUser>() || {}) as SessionPermissionUser,
  loaded: false,
});

let loading: Promise<void> | null = null;

export function syncSessionPermission(): void {
  state.menus = (getPermissionList<SessionPermissionItem[]>() || []) as SessionPermissionItem[];
  state.features = getFeatures();
  state.user = (getUserInfo<SessionPermissionUser>() || {}) as SessionPermissionUser;
}

export function resetSessionPermissions(): void {
  state.menus = [];
  state.features = undefined;
  state.user = {};
  state.loaded = false;
  loading = null;
}

export async function loadSessionPermissions(force = false): Promise<void> {
  if (loading) return loading;
  if (state.loaded && !force) return;

  loading = UserService.getPermission()
    .then((response: LoginSessionPayload) => {
      setLoginSession(response);
      syncSessionPermission();
    })
    .catch(() => {
      // 保留本地缓存；后端接口仍会执行真实授权。
    })
    .finally(() => {
      state.loaded = true;
      loading = null;
    });
  return loading;
}

export function useSessionPermission() {
  return {
    permissionState: state,
    loadSessionPermissions,
    syncSessionPermission,
    resetSessionPermissions,
  };
}
