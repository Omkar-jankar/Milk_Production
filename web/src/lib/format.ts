export function todayIsoDate(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function nowTimeHms(): string {
  const d = new Date();
  return [d.getHours(), d.getMinutes(), d.getSeconds()]
    .map((v) => String(v).padStart(2, '0'))
    .join(':');
}

export function parseMoney(val: string | number | null | undefined): number {
  if (typeof val === 'number') return Number.isFinite(val) ? val : 0;
  if (!val) return 0;
  const parsed = Number.parseFloat(String(val));
  return Number.isFinite(parsed) ? parsed : 0;
}

export function formatMoney(val: string | number | null | undefined): string {
  return parseMoney(val).toFixed(2);
}

export function formatInr(val: string | number | null | undefined): string {
  const num = parseMoney(val);
  return `₹${num.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
}

export function formatLiters(val: number | null | undefined): string {
  const num = typeof val === 'number' && Number.isFinite(val) ? val : 0;
  return `${num.toFixed(2)} L`;
}

export function currentTenDayRange(refIso = todayIsoDate()): { start: string; end: string } {
  const [yStr, mStr, dStr] = refIso.split('-');
  const y = Number(yStr);
  const m = Number(mStr);
  const day = Number(dStr);
  const lastDay = new Date(y, m, 0).getDate();
  if (day <= 10) {
    return { start: `${yStr}-${mStr}-01`, end: `${yStr}-${mStr}-10` };
  }
  if (day <= 20) {
    return { start: `${yStr}-${mStr}-11`, end: `${yStr}-${mStr}-20` };
  }
  return {
    start: `${yStr}-${mStr}-21`,
    end: `${yStr}-${mStr}-${String(lastDay).padStart(2, '0')}`,
  };
}

export function monthDateRange(year: number, month1To12: number): { start: string; end: string } {
  const mStr = String(month1To12).padStart(2, '0');
  const last = new Date(year, month1To12, 0).getDate();
  return { start: `${year}-${mStr}-01`, end: `${year}-${mStr}-${String(last).padStart(2, '0')}` };
}

export function downloadCsvWithBom(filename: string, headers: string[], rows: unknown[][], escapeCell: (v: unknown) => string): void {
  const lines = [headers.map(escapeCell).join(',')];
  for (const r of rows) {
    lines.push(r.map(escapeCell).join(','));
  }
  const csvContent = '\uFEFF' + lines.join('\r\n');
  const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename.replace(/[^a-zA-Z0-9._-]/g, '_');
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

export function downloadUtf8CsvText(filename: string, csvWithBom: string): void {
  const content = csvWithBom.startsWith('\uFEFF') ? csvWithBom : '\uFEFF' + csvWithBom;
  const blob = new Blob([content], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename.replace(/[^a-zA-Z0-9._-]/g, '_');
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

export function formatShortDateTime(millis?: number | null): string {
  if (!millis) return '—';
  try {
    return new Date(millis).toLocaleString('en-IN', {
      day: '2-digit',
      month: 'short',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return '—';
  }
}

export function nextNumericId(items: { data: Record<string, unknown> }[], field: string): number {
  let max = 0;
  for (const it of items) {
    const val = Number(it.data[field] ?? 0);
    if (Number.isFinite(val) && val > max) max = val;
  }
  return max + 1;
}
