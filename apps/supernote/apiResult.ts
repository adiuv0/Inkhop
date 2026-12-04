export function apiResult<T>(response: unknown, operation: string): T {
  const value = response as {
    success?: boolean;
    result?: T;
    error?: {message?: string};
  } | null;
  if (value?.success !== true) {
    throw new Error(
      `${operation} failed: ${value?.error?.message ?? 'No result returned'}`,
    );
  }
  return value.result as T;
}

export function requireTrueResult(response: unknown, operation: string): void {
  if (apiResult<boolean>(response, operation) !== true) {
    throw new Error(`${operation} failed: the device did not confirm success.`);
  }
}
