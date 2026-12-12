import React, { useCallback, useEffect, useState } from 'react';
import { User } from 'firebase/auth';
import {
  AlertTriangle,
  ChevronRight,
  Cloud,
  CloudUpload,
  Download,
  FileAudio,
  FileJson,
  FileText,
  Folder,
  Loader2,
  LogOut,
  Pencil,
  Play,
  RefreshCw,
  Search,
  Trash2,
  Upload,
  X,
} from 'lucide-react';
import {
  deleteDriveFile,
  downloadDriveFileBlob,
  DriveAuthError,
  DriveFileItem,
  findDriveFileByName,
  isAudioFile,
  isFolder,
  isJsonBackupFile,
  listDriveFiles,
  renameDriveFile,
  uploadFileToDrive,
  uploadJsonBackupToDrive,
} from '../services/googleDriveApi';
import { googleSignIn, initAuth, logout } from '../services/googleDriveAuth';

export interface DriveAudioImportPayload {
  id: string;
  name: string;
  blob: Blob;
  sizeBytes: number;
}

interface GoogleDriveViewProps {
  buildBackupPayload: () => Record<string, unknown>;
  onImportDriveAudio: (payload: DriveAudioImportPayload) => void;
  onRestoreBackup: (payload: Record<string, unknown>) => void;
  onNotify: (message: string) => void;
}

type PendingAction =
  | { type: 'delete'; file: DriveFileItem }
  | { type: 'rename'; file: DriveFileItem; nextName: string }
  | { type: 'backup'; existingFile: DriveFileItem | null }
  | { type: 'upload'; files: File[] };

function formatBytes(size?: string | number): string {
  const num = typeof size === 'string' ? Number(size) : size;
  if (!num || !Number.isFinite(num)) return '—';
  if (num < 1024) return `${num} B`;
  if (num < 1024 * 1024) return `${(num / 1024).toFixed(1)} KB`;
  if (num < 1024 * 1024 * 1024) return `${(num / (1024 * 1024)).toFixed(1)} MB`;
  return `${(num / (1024 * 1024 * 1024)).toFixed(2)} GB`;
}

function formatDate(iso?: string): string {
  if (!iso) return '—';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '—';
  return d.toLocaleDateString(undefined, {
    year: 'numeric',
    month: 'short',
    day: 'numeric',
  });
}

export const GoogleDriveView: React.FC<GoogleDriveViewProps> = ({
  buildBackupPayload,
  onImportDriveAudio,
  onRestoreBackup,
  onNotify,
}) => {
  const [user, setUser] = useState<User | null>(null);
  const [needsAuth, setNeedsAuth] = useState(true);
  const [isLoggingIn, setIsLoggingIn] = useState(false);

  const [files, setFiles] = useState<DriveFileItem[]>([]);
  const [nextPageToken, setNextPageToken] = useState<string | undefined>(undefined);
  const [loading, setLoading] = useState(false);
  const [busyFileId, setBusyFileId] = useState<string | null>(null);
  const [mutating, setMutating] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [audioOnly, setAudioOnly] = useState(true);
  const [searchText, setSearchText] = useState('');
  const [appliedSearch, setAppliedSearch] = useState('');
  const [breadcrumbs, setBreadcrumbs] = useState<Array<{ id: string; name: string }>>([
    { id: 'root', name: 'My Drive' },
  ]);

  const [pendingAction, setPendingAction] = useState<PendingAction | null>(null);

  const currentFolder = breadcrumbs[breadcrumbs.length - 1];

  const loadFiles = useCallback(
    async (opts?: { folderId?: string; search?: string; audioOnly?: boolean; pageToken?: string; append?: boolean }) => {
      setLoading(true);
      setError(null);
      try {
        const res = await listDriveFiles({
          folderId: opts?.folderId ?? currentFolder.id,
          search: opts?.search ?? appliedSearch,
          audioOnly: opts?.audioOnly ?? audioOnly,
          pageToken: opts?.pageToken,
        });
        setFiles((prev) => (opts?.append ? [...prev, ...res.files] : res.files));
        setNextPageToken(res.nextPageToken);
      } catch (err) {
        if (err instanceof DriveAuthError) {
          setNeedsAuth(true);
          setFiles([]);
          setError(err.message);
        } else {
          setError(err instanceof Error ? err.message : 'Unable to load Google Drive files.');
        }
      } finally {
        setLoading(false);
      }
    },
    [appliedSearch, audioOnly, currentFolder.id],
  );

  useEffect(() => {
    const unsubscribe = initAuth(
      (signedInUser) => {
        setUser(signedInUser);
        setNeedsAuth(false);
      },
      () => {
        setUser(null);
        setNeedsAuth(true);
      },
    );
    return () => unsubscribe();
  }, []);

  useEffect(() => {
    if (!needsAuth) {
      void loadFiles();
    }
  }, [needsAuth, loadFiles]);

  const handleSignIn = async () => {
    setIsLoggingIn(true);
    setError(null);
    try {
      const result = await googleSignIn();
      setUser(result.user);
      setNeedsAuth(false);
      onNotify(`Connected Google Drive as ${result.user.email ?? result.user.displayName ?? 'Google User'}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Google sign-in was cancelled or failed.');
    } finally {
      setIsLoggingIn(false);
    }
  };

  const handleSignOut = async () => {
    await logout();
    setUser(null);
    setNeedsAuth(true);
    setFiles([]);
    setNextPageToken(undefined);
    setBreadcrumbs([{ id: 'root', name: 'My Drive' }]);
    onNotify('Disconnected Google Drive');
  };

  const handleImportAudio = async (file: DriveFileItem) => {
    setBusyFileId(file.id);
    setError(null);
    try {
      const blob = await downloadDriveFileBlob(file.id);
      onImportDriveAudio({
        id: file.id,
        name: file.name,
        blob,
        sizeBytes: Number(file.size) || blob.size,
      });
    } catch (err) {
      if (err instanceof DriveAuthError) {
        setNeedsAuth(true);
      }
      setError(err instanceof Error ? err.message : `Failed to download ${file.name}.`);
    } finally {
      setBusyFileId(null);
    }
  };

  const handleRestoreJsonBackup = async (file: DriveFileItem) => {
    setBusyFileId(file.id);
    setError(null);
    try {
      const blob = await downloadDriveFileBlob(file.id);
      const text = await blob.text();
      const parsed = JSON.parse(text) as Record<string, unknown>;
      onRestoreBackup(parsed);
    } catch (err) {
      if (err instanceof DriveAuthError) {
        setNeedsAuth(true);
      }
      setError(err instanceof Error ? err.message : `Failed to restore backup from ${file.name}.`);
    } finally {
      setBusyFileId(null);
    }
  };

  const requestBackupConfirmation = async () => {
    setError(null);
    setMutating(true);
    try {
      const existing = await findDriveFileByName('aurelis-music-backup.json');
      setPendingAction({ type: 'backup', existingFile: existing });
    } catch (err) {
      if (err instanceof DriveAuthError) {
        setNeedsAuth(true);
      }
      setError(err instanceof Error ? err.message : 'Could not check Google Drive for existing backups.');
    } finally {
      setMutating(false);
    }
  };

  const executePendingAction = async () => {
    if (!pendingAction) return;
    setMutating(true);
    setError(null);
    try {
      if (pendingAction.type === 'delete') {
        await deleteDriveFile(pendingAction.file.id);
        setFiles((prev) => prev.filter((f) => f.id !== pendingAction.file.id));
        onNotify(`Deleted "${pendingAction.file.name}" from Google Drive`);
      } else if (pendingAction.type === 'rename') {
        const trimmed = pendingAction.nextName.trim();
        if (!trimmed) {
          setError('File name cannot be empty.');
          return;
        }
        const updated = await renameDriveFile(pendingAction.file.id, trimmed);
        setFiles((prev) => prev.map((f) => (f.id === updated.id ? updated : f)));
        onNotify(`Renamed file to "${updated.name}"`);
      } else if (pendingAction.type === 'backup') {
        const payload = buildBackupPayload();
        const saved = await uploadJsonBackupToDrive(
          'aurelis-music-backup.json',
          payload,
          pendingAction.existingFile?.id,
        );
        onNotify(
          pendingAction.existingFile
            ? `Updated "${saved.name}" in Google Drive`
            : `Saved "${saved.name}" to Google Drive`,
        );
        await loadFiles();
      } else if (pendingAction.type === 'upload') {
        for (const file of pendingAction.files) {
          await uploadFileToDrive(file, currentFolder.id);
        }
        onNotify(
          `Uploaded ${pendingAction.files.length} ${
            pendingAction.files.length === 1 ? 'file' : 'files'
          } to Google Drive`,
        );
        await loadFiles();
      }
      setPendingAction(null);
    } catch (err) {
      if (err instanceof DriveAuthError) {
        setNeedsAuth(true);
        setPendingAction(null);
      }
      setError(err instanceof Error ? err.message : 'Google Drive action failed.');
    } finally {
      setMutating(false);
    }
  };

  if (needsAuth) {
    return (
      <div className="max-w-3xl mx-auto py-8 space-y-6">
        <div className="border-b border-black/10 dark:border-white/10 pb-5">
          <h1 className="text-3xl font-extrabold tracking-tight">Google Drive</h1>
          <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
            Stream your lossless audio files directly from Google Drive and sync Aurelis Music backups.
          </p>
        </div>

        <div className="rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] p-8 sm:p-10 text-center space-y-5">
          <div className="w-14 h-14 rounded-2xl bg-[#FA2D48]/12 text-[#FA2D48] flex items-center justify-center mx-auto">
            <Cloud className="w-7 h-7" />
          </div>
          <div className="space-y-2 max-w-md mx-auto">
            <h2 className="text-xl font-bold">Connect your Google Drive</h2>
            <p className="text-sm text-[#6E6E73] dark:text-[#98989F]">
              Browse folders, import FLAC/WAV/MP3 tracks straight into your Aurelis library, and save or restore playlists and equalizer presets.
            </p>
          </div>

          {error && (
            <div className="max-w-md mx-auto px-4 py-3 rounded-xl bg-[#FA2D48]/10 border border-[#FA2D48]/30 text-xs text-[#FA2D48] font-medium">
              {error}
            </div>
          )}

          <div className="pt-2 flex justify-center">
            <button
              type="button"
              onClick={handleSignIn}
              disabled={isLoggingIn}
              className="gsi-material-button inline-flex items-center gap-3 px-5 py-2.5 rounded-full bg-white text-[#1F1F1F] border border-[#747775]/40 shadow-sm hover:bg-[#F8FAFD] hover:shadow transition-all text-sm font-medium disabled:opacity-60 cursor-pointer"
            >
              <span className="w-5 h-5 flex items-center justify-center shrink-0">
                <svg
                  version="1.1"
                  xmlns="http://www.w3.org/2000/svg"
                  viewBox="0 0 48 48"
                  className="w-5 h-5 block"
                >
                  <path
                    fill="#EA4335"
                    d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z"
                  />
                  <path
                    fill="#4285F4"
                    d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z"
                  />
                  <path
                    fill="#FBBC05"
                    d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z"
                  />
                  <path
                    fill="#34A853"
                    d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z"
                  />
                  <path fill="none" d="M0 0h48v48H0z" />
                </svg>
              </span>
              <span>{isLoggingIn ? 'Signing in…' : 'Sign in with Google'}</span>
            </button>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="max-w-6xl mx-auto space-y-6 pb-8">
      {/* Header & Account Bar */}
      <div className="flex flex-col sm:flex-row sm:items-end justify-between gap-4 border-b border-black/10 dark:border-white/10 pb-5">
        <div>
          <h1 className="text-3xl font-extrabold tracking-tight">Google Drive</h1>
          <p className="text-sm text-[#6E6E73] dark:text-[#98989F] mt-1">
            Connected as{' '}
            <span className="font-semibold text-black dark:text-white">
              {user?.displayName || user?.email || 'Google Account'}
            </span>
            {user?.email && user?.displayName ? ` (${user.email})` : ''}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <button
            type="button"
            onClick={requestBackupConfirmation}
            disabled={mutating}
            className="inline-flex items-center gap-2 px-3.5 py-2 rounded-xl bg-[#FA2D48] text-white text-xs font-semibold hover:bg-[#e4243e] transition-colors disabled:opacity-60 whitespace-nowrap"
          >
            <CloudUpload className="w-3.5 h-3.5" />
            Save Backup to Drive
          </button>

          <label className="inline-flex items-center gap-2 px-3.5 py-2 rounded-xl border border-black/15 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors cursor-pointer whitespace-nowrap">
            <Upload className="w-3.5 h-3.5" />
            Upload Audio
            <input
              type="file"
              accept="audio/*"
              multiple
              className="hidden"
              onChange={(e) => {
                const selected = e.target.files ? Array.from(e.target.files) : [];
                if (selected.length > 0) {
                  setPendingAction({ type: 'upload', files: selected });
                }
                e.target.value = '';
              }}
            />
          </label>

          <button
            type="button"
            onClick={() => void loadFiles()}
            disabled={loading}
            aria-label="Refresh Drive files"
            className="p-2 rounded-xl border border-black/15 dark:border-white/15 text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10 transition-colors"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
          </button>

          <button
            type="button"
            onClick={() => void handleSignOut()}
            className="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl border border-black/15 dark:border-white/15 text-xs font-semibold text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10 transition-colors whitespace-nowrap"
          >
            <LogOut className="w-3.5 h-3.5" />
            Sign Out
          </button>
        </div>
      </div>

      {/* Filter, Search & Breadcrumbs */}
      <div className="flex flex-col md:flex-row md:items-center justify-between gap-3">
        <nav aria-label="Drive folder breadcrumbs" className="flex items-center gap-1 flex-wrap text-xs font-semibold">
          {breadcrumbs.map((crumb, index) => {
            const isLast = index === breadcrumbs.length - 1;
            return (
              <React.Fragment key={crumb.id}>
                {index > 0 && <ChevronRight className="w-3.5 h-3.5 text-[#6E6E73] dark:text-[#98989F]" />}
                <button
                  type="button"
                  onClick={() => {
                    setAppliedSearch('');
                    setSearchText('');
                    setBreadcrumbs((prev) => prev.slice(0, index + 1));
                  }}
                  className={`px-2 py-1 rounded-lg transition-colors ${
                    isLast
                      ? 'text-black dark:text-white bg-black/6 dark:bg-white/10'
                      : 'text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white'
                  }`}
                >
                  {crumb.name}
                </button>
              </React.Fragment>
            );
          })}
        </nav>

        <div className="flex flex-wrap items-center gap-2.5">
          <form
            onSubmit={(e) => {
              e.preventDefault();
              setAppliedSearch(searchText);
            }}
            className="relative"
          >
            <Search className="w-3.5 h-3.5 text-[#6E6E73] dark:text-[#98989F] absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="search"
              value={searchText}
              onChange={(e) => {
                setSearchText(e.target.value);
                if (!e.target.value.trim()) setAppliedSearch('');
              }}
              placeholder="Search Google Drive"
              className="w-56 pl-8 pr-3 py-1.5 rounded-xl bg-black/5 dark:bg-white/8 text-xs placeholder:text-[#6E6E73] dark:placeholder:text-[#98989F] focus:outline-none focus:ring-2 focus:ring-[#FA2D48]/60"
            />
          </form>

          <div className="inline-flex p-1 rounded-xl bg-black/5 dark:bg-white/10">
            <button
              type="button"
              onClick={() => setAudioOnly(true)}
              className={`px-3 py-1 text-xs font-semibold rounded-lg transition-colors ${
                audioOnly
                  ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                  : 'text-[#6E6E73] dark:text-[#98989F]'
              }`}
            >
              Audio &amp; Folders
            </button>
            <button
              type="button"
              onClick={() => setAudioOnly(false)}
              className={`px-3 py-1 text-xs font-semibold rounded-lg transition-colors ${
                !audioOnly
                  ? 'bg-white dark:bg-[#2C2C2E] text-black dark:text-white shadow-sm'
                  : 'text-[#6E6E73] dark:text-[#98989F]'
              }`}
            >
              All Files
            </button>
          </div>
        </div>
      </div>

      {error && (
        <div className="px-4 py-3 rounded-xl bg-[#FA2D48]/10 border border-[#FA2D48]/30 text-xs text-[#FA2D48] font-medium flex items-center justify-between gap-3">
          <span>{error}</span>
          <button
            type="button"
            onClick={() => setError(null)}
            aria-label="Dismiss error"
            className="p-1 hover:opacity-75"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* File List */}
      {loading && files.length === 0 ? (
        <div className="py-16 flex flex-col items-center justify-center gap-3 text-sm text-[#6E6E73] dark:text-[#98989F]">
          <Loader2 className="w-6 h-6 animate-spin text-[#FA2D48]" />
          <span>Loading files from Google Drive…</span>
        </div>
      ) : files.length === 0 ? (
        <div className="py-16 text-center rounded-2xl border border-black/10 dark:border-white/10 bg-[#F7F7F9] dark:bg-[#141416] space-y-2">
          <p className="text-base font-semibold">No matching files found</p>
          <p className="text-xs text-[#6E6E73] dark:text-[#98989F]">
            {audioOnly
              ? 'Switch to "All Files" to browse backups and other documents, or upload audio tracks.'
              : 'This folder is empty or no files matched your search.'}
          </p>
        </div>
      ) : (
        <div className="divide-y divide-black/8 dark:divide-white/10 border-t border-b border-black/8 dark:border-white/10">
          {files.map((file) => {
            const folder = isFolder(file);
            const audio = isAudioFile(file);
            const jsonBackup = isJsonBackupFile(file);
            const isBusy = busyFileId === file.id;

            return (
              <div
                key={file.id}
                className="flex items-center gap-3 py-3 px-2 hover:bg-black/[0.03] dark:hover:bg-white/[0.04] transition-colors rounded-lg"
              >
                <div className="w-9 h-9 rounded-xl bg-black/5 dark:bg-white/8 flex items-center justify-center shrink-0">
                  {folder ? (
                    <Folder className="w-4 h-4 text-[#FA2D48]" />
                  ) : audio ? (
                    <FileAudio className="w-4 h-4 text-[#FA2D48]" />
                  ) : jsonBackup ? (
                    <FileJson className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F]" />
                  ) : (
                    <FileText className="w-4 h-4 text-[#6E6E73] dark:text-[#98989F]" />
                  )}
                </div>

                {folder ? (
                  <button
                    type="button"
                    onClick={() => {
                      setAppliedSearch('');
                      setSearchText('');
                      setBreadcrumbs((prev) => [...prev, { id: file.id, name: file.name }]);
                    }}
                    className="flex-1 min-w-0 text-left"
                  >
                    <div className="text-sm font-semibold truncate hover:text-[#FA2D48] transition-colors">
                      {file.name}
                    </div>
                    <div className="text-xs text-[#6E6E73] dark:text-[#98989F]">
                      Folder · Modified {formatDate(file.modifiedTime)}
                    </div>
                  </button>
                ) : (
                  <div className="flex-1 min-w-0">
                    <div className="text-sm font-semibold truncate">{file.name}</div>
                    <div className="text-xs text-[#6E6E73] dark:text-[#98989F] font-mono tabular-nums">
                      {formatBytes(file.size)} · {formatDate(file.modifiedTime)}
                    </div>
                  </div>
                )}

                <div className="flex items-center gap-1.5 shrink-0">
                  {audio && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleImportAudio(file)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-[#FA2D48] text-white text-xs font-semibold hover:bg-[#e4243e] transition-colors disabled:opacity-60 whitespace-nowrap"
                    >
                      {isBusy ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <Play className="w-3.5 h-3.5 fill-current" />
                      )}
                      {isBusy ? 'Loading…' : 'Import & Play'}
                    </button>
                  )}

                  {jsonBackup && (
                    <button
                      type="button"
                      disabled={isBusy}
                      onClick={() => void handleRestoreJsonBackup(file)}
                      className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg border border-black/15 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors disabled:opacity-60 whitespace-nowrap"
                    >
                      {isBusy ? (
                        <Loader2 className="w-3.5 h-3.5 animate-spin" />
                      ) : (
                        <Download className="w-3.5 h-3.5" />
                      )}
                      Restore
                    </button>
                  )}

                  <button
                    type="button"
                    onClick={() =>
                      setPendingAction({ type: 'rename', file, nextName: file.name })
                    }
                    aria-label={`Rename ${file.name}`}
                    className="p-2 rounded-lg text-[#6E6E73] dark:text-[#98989F] hover:text-black dark:hover:text-white hover:bg-black/5 dark:hover:bg-white/10 transition-colors"
                  >
                    <Pencil className="w-3.5 h-3.5" />
                  </button>

                  <button
                    type="button"
                    onClick={() => setPendingAction({ type: 'delete', file })}
                    aria-label={`Delete ${file.name}`}
                    className="p-2 rounded-lg text-[#6E6E73] dark:text-[#98989F] hover:text-[#FA2D48] hover:bg-[#FA2D48]/10 transition-colors"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}

      {nextPageToken && (
        <div className="flex justify-center pt-2">
          <button
            type="button"
            disabled={loading}
            onClick={() => void loadFiles({ pageToken: nextPageToken, append: true })}
            className="px-4 py-2 rounded-xl border border-black/15 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors disabled:opacity-60"
          >
            {loading ? 'Loading more…' : 'Load More Files'}
          </button>
        </div>
      )}

      {/* Mandatory Confirmation Dialog for Mutating & Destructive Drive Actions */}
      {pendingAction && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/65 backdrop-blur-sm"
          onClick={() => {
            if (!mutating) setPendingAction(null);
          }}
        >
          <div
            role="dialog"
            aria-modal="true"
            className="w-full max-w-md rounded-2xl border border-black/12 dark:border-white/15 bg-white dark:bg-[#18181C] p-6 space-y-4 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start gap-3">
              <div className="w-10 h-10 rounded-xl bg-[#FA2D48]/12 text-[#FA2D48] flex items-center justify-center shrink-0">
                <AlertTriangle className="w-5 h-5" />
              </div>
              <div className="min-w-0 flex-1">
                <h3 className="text-base font-bold">
                  {pendingAction.type === 'delete'
                    ? 'Delete file from Google Drive?'
                    : pendingAction.type === 'rename'
                      ? 'Rename Google Drive file'
                      : pendingAction.type === 'backup'
                        ? pendingAction.existingFile
                          ? 'Overwrite Google Drive backup?'
                          : 'Save backup to Google Drive?'
                        : `Upload ${pendingAction.files.length} ${
                            pendingAction.files.length === 1 ? 'file' : 'files'
                          } to Google Drive?`}
                </h3>
                <p className="text-xs text-[#6E6E73] dark:text-[#98989F] mt-1">
                  {pendingAction.type === 'delete' &&
                    `Are you sure you want to permanently delete "${pendingAction.file.name}" from your Google Drive? This action cannot be undone.`}
                  {pendingAction.type === 'rename' &&
                    `Update the name of "${pendingAction.file.name}" in your Google Drive.`}
                  {pendingAction.type === 'backup' &&
                    (pendingAction.existingFile
                      ? 'This will overwrite your existing "aurelis-music-backup.json" file in Google Drive with your current preferences, equalizer settings, and playlists.'
                      : 'This will create a new "aurelis-music-backup.json" file in your Google Drive containing your preferences, equalizer settings, and playlists.')}
                  {pendingAction.type === 'upload' &&
                    `The following file(s) will be uploaded to "${currentFolder.name}" in your Google Drive:`}
                </p>
              </div>
            </div>

            {pendingAction.type === 'rename' && (
              <input
                type="text"
                value={pendingAction.nextName}
                onChange={(e) =>
                  setPendingAction({ ...pendingAction, nextName: e.target.value })
                }
                aria-label="New file name"
                className="w-full px-3.5 py-2 rounded-xl bg-black/5 dark:bg-white/8 border border-black/12 dark:border-white/15 text-sm focus:outline-none focus:ring-2 focus:ring-[#FA2D48]"
                autoFocus
              />
            )}

            {pendingAction.type === 'upload' && (
              <ul className="max-h-36 overflow-y-auto space-y-1 rounded-xl bg-black/[0.03] dark:bg-white/[0.05] p-3 text-xs">
                {pendingAction.files.map((f, idx) => (
                  <li key={`${f.name}-${idx}`} className="flex items-center justify-between gap-2">
                    <span className="truncate font-medium">{f.name}</span>
                    <span className="font-mono text-[#6E6E73] dark:text-[#98989F] shrink-0">
                      {formatBytes(f.size)}
                    </span>
                  </li>
                ))}
              </ul>
            )}

            <div className="flex items-center justify-end gap-2 pt-2">
              <button
                type="button"
                disabled={mutating}
                onClick={() => setPendingAction(null)}
                className="px-4 py-2 rounded-xl border border-black/15 dark:border-white/15 text-xs font-semibold hover:bg-black/5 dark:hover:bg-white/10 transition-colors disabled:opacity-60"
              >
                Cancel
              </button>
              <button
                type="button"
                disabled={mutating}
                onClick={() => void executePendingAction()}
                className="inline-flex items-center gap-2 px-4 py-2 rounded-xl bg-[#FA2D48] text-white text-xs font-semibold hover:bg-[#e4243e] transition-colors disabled:opacity-60"
              >
                {mutating && <Loader2 className="w-3.5 h-3.5 animate-spin" />}
                {pendingAction.type === 'delete'
                  ? 'Delete Permanently'
                  : pendingAction.type === 'rename'
                    ? 'Confirm Rename'
                    : pendingAction.type === 'backup'
                      ? pendingAction.existingFile
                        ? 'Overwrite Backup'
                        : 'Save Backup'
                      : 'Confirm Upload'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
