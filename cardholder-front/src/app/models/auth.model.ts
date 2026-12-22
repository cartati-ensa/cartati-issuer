export interface LoginRequest {
  phoneNumber: string;
  password: string;
}

export interface LoginResponse {
  userId: string;
  role: 'ADMIN' | 'AGENT' | 'CLIENT' | 'MERCHANT';
  passwordChangeRequired: boolean;
  token: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}
