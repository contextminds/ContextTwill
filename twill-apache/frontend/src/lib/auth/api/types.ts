export type AccessToken = {
  token: string;
};

export type ApiError = {
  code: string;
  message: string;
};

export type User = {
  id: string;
  email: string;
  nick: string;
  locale: string | null;
};
