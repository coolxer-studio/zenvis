import { strToU8, zipSync } from 'fflate';
import type { WorkspaceFile } from './types';

export function downloadBlob(blob: Blob, fileName: string) {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  anchor.rel = 'noopener';
  document.body.appendChild(anchor);
  anchor.click();
  anchor.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 1500);
}

export function downloadText(text: string, fileName: string, mime = 'application/json;charset=utf-8') {
  downloadBlob(new Blob([text], { type: mime }), fileName);
}

export async function copyText(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text);
    return;
  } catch {
    const textarea = document.createElement('textarea');
    textarea.value = text;
    textarea.setAttribute('readonly', 'readonly');
    textarea.style.position = 'fixed';
    textarea.style.opacity = '0';
    document.body.appendChild(textarea);
    textarea.select();
    document.execCommand('copy');
    textarea.remove();
  }
}

function timestamp(): string {
  const now = new Date();
  const pad = (value: number) => String(value).padStart(2, '0');
  return `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(
    now.getMinutes(),
  )}`;
}

export function buildWorkspaceArchive(files: WorkspaceFile[]): {
  fileName: string;
  data: Uint8Array;
} {
  const archive: Record<string, Uint8Array> = {};
  for (const file of files) {
    if (archive[file.fileName]) {
      continue;
    }
    archive[file.fileName] = strToU8(file.text);
  }
  const zipped = zipSync(archive, { level: 6 });
  return { fileName: `zenvis-meta-${timestamp()}.zip`, data: zipped };
}

export function exportWorkspaceZip(files: WorkspaceFile[]) {
  const archive = buildWorkspaceArchive(files);
  downloadBlob(new Blob([archive.data.buffer as ArrayBuffer], { type: 'application/zip' }), archive.fileName);
}
