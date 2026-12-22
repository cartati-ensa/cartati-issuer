export interface LoginRequest {
  phoneNumber: string;
  password: string;
}

export interface LoginResponse {
  userId: string;
  role: 'ADMIN' | 'AGENT' | 'CLIENT';
  passwordChangeRequired: boolean;
  token: string;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}
