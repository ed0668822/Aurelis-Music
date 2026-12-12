import { clearAccessToken, getAccessToken } from './googleDriveAuth';

const DRIVE_API_BASE = 'https://www.googleapis.com/drive/v3';
const DRIVE_UPLOAD_BASE = 'https://www.googleapis.com/upload/drive/v3';

export interface DriveFileItem {
  id: string;
  name: string;
  mimeType: string;
  size?: string;
  modifiedTime?: string;
  parents?: string[];
}

export class DriveAuthError extends Error {
  constructor(message = 'Google Drive session expired. Please sign in again.') {
    super(message);
    this.name = 'DriveAuthError';
  }
}

async function requireToken(): Promise<string> {
  const token = await getAccessToken();
  if (!token) {
    throw new DriveAuthError('Sign in with Google to access Google Drive.');
  }
  return token;
}

async function driveFetch(url: string, init: RequestInit = {}): Promise<Response> {
  const token = await requireToken();
  const headers = new Headers(init.headers);
  headers.set('Authorization', `Bearer ${token}`);

  const response = await fetch(url, { ...init, headers });
  if (response.status === 401) {
    clearAccessToken();
    throw new DriveAuthError();
  }
  if (!response.ok) {
    let detail = `Google Drive request failed (${response.status})`;
    try {
      const errJson = await response.json();
      if (errJson?.error?.message) {
        detail = errJson.error.message;
      }
    } catch {
      // keep status message
    }
    throw new Error(detail);
  }
  return response;
}

function escapeDriveQuery(value: string): string {
  return value.replace(/\\/g, '\\\\').replace(/'/g, "\\'");
}

export async function listDriveFiles(options: {
  folderId?: string;
  search?: string;
  audioOnly?: boolean;
  pageToken?: string;
}): Promise<{ files: DriveFileItem[]; nextPageToken?: string }> {
  const clauses: string[] = ['trashed = false'];

  if (options.search?.trim()) {
    clauses.push(`name contains '${escapeDriveQuery(options.search.trim())}'`);
  } else if (options.folderId) {
    clauses.push(`'${escapeDriveQuery(options.folderId)}' in parents`);
  }

  if (options.audioOnly) {
    clauses.push(
      "(mimeType contains 'audio/' or mimeType = 'application/vnd.google-apps.folder' or name contains '.flac' or name contains '.mp3' or name contains '.wav' or name contains '.m4a' or name contains '.ogg' or name contains '.opus')",
    );
  }

  const params = new URLSearchParams({
    q: clauses.join(' and '),
    fields: 'nextPageToken,files(id,name,mimeType,size,modifiedTime,parents)',
    orderBy: 'folder,modifiedTime desc',
    pageSize: '40',
  });
  if (options.pageToken) {
    params.set('pageToken', options.pageToken);
  }

  const res = await driveFetch(`${DRIVE_API_BASE}/files?${params.toString()}`);
  const data = await res.json();
  return {
    files: Array.isArray(data.files) ? (data.files as DriveFileItem[]) : [],
    nextPageToken: typeof data.nextPageToken === 'string' ? data.nextPageToken : undefined,
  };
}

export async function findDriveFileByName(name: string): Promise<DriveFileItem | null> {
  const params = new URLSearchParams({
    q: `trashed = false and name = '${escapeDriveQuery(name)}'`,
    fields: 'files(id,name,mimeType,size,modifiedTime)',
    pageSize: '1',
  });
  const res = await driveFetch(`${DRIVE_API_BASE}/files?${params.toString()}`);
  const data = await res.json();
  const files = Array.isArray(data.files) ? (data.files as DriveFileItem[]) : [];
  return files[0] ?? null;
}

export async function downloadDriveFileBlob(fileId: string): Promise<Blob> {
  const res = await driveFetch(`${DRIVE_API_BASE}/files/${encodeURIComponent(fileId)}?alt=media`);
  return res.blob();
}

export async function uploadJsonBackupToDrive(
  filename: string,
  payload: unknown,
  existingFileId?: string,
): Promise<DriveFileItem> {
  const boundary = `aurelis_boundary_${Date.now()}`;
  const metadata = existingFileId
    ? { name: filename, mimeType: 'application/json' }
    : { name: filename, mimeType: 'application/json' };
  const jsonContent = JSON.stringify(payload, null, 2);

  const body =
    `--${boundary}\r\n` +
    `Content-Type: application/json; charset=UTF-8\r\n\r\n` +
    `${JSON.stringify(metadata)}\r\n` +
    `--${boundary}\r\n` +
    `Content-Type: application/json\r\n\r\n` +
    `${jsonContent}\r\n` +
    `--${boundary}--`;

  const url = existingFileId
    ? `${DRIVE_UPLOAD_BASE}/files/${encodeURIComponent(existingFileId)}?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime`
    : `${DRIVE_UPLOAD_BASE}/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime`;

  const res = await driveFetch(url, {
    method: existingFileId ? 'PATCH' : 'POST',
    headers: {
      'Content-Type': `multipart/related; boundary=${boundary}`,
    },
    body,
  });
  return (await res.json()) as DriveFileItem;
}

export async function uploadFileToDrive(file: File, folderId?: string): Promise<DriveFileItem> {
  const metadata: Record<string, unknown> = {
    name: file.name,
    mimeType: file.type || 'application/octet-stream',
  };
  if (folderId && folderId !== 'root') {
    metadata.parents = [folderId];
  }

  const form = new FormData();
  form.append('metadata', new Blob([JSON.stringify(metadata)], { type: 'application/json' }));
  form.append('file', file);

  const res = await driveFetch(
    `${DRIVE_UPLOAD_BASE}/files?uploadType=multipart&fields=id,name,mimeType,size,modifiedTime`,
    {
      method: 'POST',
      body: form,
    },
  );
  return (await res.json()) as DriveFileItem;
}

export async function renameDriveFile(fileId: string, newName: string): Promise<DriveFileItem> {
  const res = await driveFetch(
    `${DRIVE_API_BASE}/files/${encodeURIComponent(fileId)}?fields=id,name,mimeType,size,modifiedTime`,
    {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: newName }),
    },
  );
  return (await res.json()) as DriveFileItem;
}

export async function deleteDriveFile(fileId: string): Promise<void> {
  await driveFetch(`${DRIVE_API_BASE}/files/${encodeURIComponent(fileId)}`, {
    method: 'DELETE',
  });
}

export function isFolder(file: DriveFileItem): boolean {
  return file.mimeType === 'application/vnd.google-apps.folder';
}

export function isAudioFile(file: DriveFileItem): boolean {
  return (
    file.mimeType.startsWith('audio/') ||
    /\.(flac|mp3|wav|m4a|alac|ogg|opus|aac)$/i.test(file.name)
  );
}

export function isJsonBackupFile(file: DriveFileItem): boolean {
  return file.mimeType === 'application/json' || file.name.toLowerCase().endsWith('.json');
}
