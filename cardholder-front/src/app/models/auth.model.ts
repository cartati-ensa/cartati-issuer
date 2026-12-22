export interface LoginRequest {
  phoneNumber: string;
  password: string;
}

export type Role = 'ADMIN' | 'AGENT' | 'CLIENT' | 'MERCHANT';

export interface LoginResponse {
  userId: string;
  role: Role;
  passwordChangeRequired: boolean;
  token: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}
