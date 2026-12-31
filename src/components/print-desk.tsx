import { useEffect, useRef, useState } from "react";
import { ChevronLeft, ChevronRight, FileText, FileUp, Minus, Plus, Printer, Usb } from "lucide-react";
import { encodePage } from "@/lib/print/encode";
import { PAPERS, type Paper } from "@/lib/print/papers";
import {
  drawImagePage,
  drawTestPage,
  drawTextPage,
  paintPreview,
  pdfPageCount,
  rasterizePaper,
  rasterizePdfPage,
  paintPdfPreview,
} from "@/lib/print/raster";
import { connectPrinter, sendJob, usbAvailable, type PrinterLink } from "@/lib/print/usb";

type Source =
  | { kind: "test" }
  | { kind: "image"; name: string; image: HTMLImageElement; width: number; height: number }
  | { kind: "text"; name: string; text: string }
  | { kind: "pdf"; name: string; data: ArrayBuffer; pages: number };

export function PrintDesk() {
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const linkRef = useRef<PrinterLink | null>(null);
  const [source, setSource] = useState<Source>({ kind: "test" });
  const [paper, setPaper] = useState<Paper>(PAPERS[0]);
  const [copies, setCopies] = useState(1);
  const [density, setDensity] = useState(3);
  const [toner, setToner] = useState(false);
  const [previewPage, setPreviewPage] = useState(0);
  const [connected, setConnected] = useState(false);
  const [busy, setBusy] = useState(false);
  const [dragOver, setDragOver] = useState(false);
  const [status, setStatus] = useState("Ready. Power on the M1005 and connect via USB OTG.");

  useEffect(() => {
    if (!usbAvailable()) return;
    const usb = (navigator as Navigator & { usb: USB }).usb;
    const onDisconnect = (rawEvent: Event) => {
      const event = rawEvent as Event & { device: USBDevice };
      if (linkRef.current?.device === event.device) {
        linkRef.current = null;
        setConnected(false);
        setStatus("Printer disconnected. Check the USB OTG cable and reconnect.");
      }
    };
    usb.addEventListener("disconnect", onDisconnect);
    return () => usb.removeEventListener("disconnect", onDisconnect);
  }, []);

  useEffect(() => {
    let cancel = false;
    const paint = async () => {
      if (document.fonts?.ready) await document.fonts.ready;
      if (cancel || !canvasRef.current) return;
      const canvas = canvasRef.current;
      if (source.kind === "pdf") {
        await paintPdfPreview(canvas, source.data, previewPage, paper);
        return;
      }
      paintPreview(canvas, paper, (ctx, w, h) => {
        if (source.kind === "image") drawImagePage(ctx, source.image, source.width, source.height, w, h);
        else if (source.kind === "text") drawTextPage(ctx, source.text, w, h);
        else drawTestPage(ctx, w, h);
      });
    };
    void paint();
    return () => {
      cancel = true;
    };
  }, [source, paper, previewPage]);

  async function onFile(file: File) {
    setStatus("Reading document…");
    setPreviewPage(0);
    const lower = file.name.toLowerCase();
    try {
      if (file.type === "application/pdf" || lower.endsWith(".pdf")) {
        const data = await file.arrayBuffer();
        const pages = await pdfPageCount(data);
        setSource({ kind: "pdf", name: file.name, data, pages });
        setStatus(`${pages} page${pages === 1 ? "" : "s"} ready to print.`);
        return;
      }
      if (file.type.startsWith("image/")) {
        const url = URL.createObjectURL(file);
        const image = new Image();
        await new Promise<void>((resolve, reject) => {
          image.onload = () => resolve();
          image.onerror = () => reject(new Error("That image could not be read."));
          image.src = url;
        });
        setSource({ kind: "image", name: file.name, image, width: image.naturalWidth, height: image.naturalHeight });
        setStatus("Photo loaded.");
        return;
      }
      const text = await file.text();
      setSource({ kind: "text", name: file.name, text });
      setStatus("Text document loaded.");
    } catch (error) {
      setStatus(error instanceof Error ? error.message : "That file could not be opened.");
    }
  }

  async function ensureLink() {
    if (linkRef.current?.device.opened) return linkRef.current;
    const link = await connectPrinter();
    linkRef.current = link;
    setConnected(true);
    return link;
  }

  async function onConnect() {
    try {
      setStatus("Select HP LaserJet M1005 in the browser USB prompt.");
      await ensureLink();
      setStatus("Printer connected and ready.");
    } catch (error) {
      setConnected(false);
      linkRef.current = null;
      setStatus(error instanceof Error ? error.message : "Could not connect to printer.");
    }
  }

  async function onPrint() {
    if (busy) return;
    setBusy(true);
    try {
      const link = await ensureLink();
      setConnected(true);
      const jobs = source.kind === "pdf" ? source.pages : 1;
      for (let copy = 0; copy < copies; copy++) {
        for (let page = 0; page < jobs; page++) {
          setStatus(`Preparing sheet ${copy * jobs + page + 1} of ${copies * jobs}…`);
          const packed =
            source.kind === "pdf"
              ? await rasterizePdfPage(source.data, page, paper)
              : await rasterizePaper(paper, (ctx, w, h) => {
                  if (source.kind === "image") drawImagePage(ctx, source.image, source.width, source.height, w, h);
                  else if (source.kind === "text") drawTextPage(ctx, source.text, w, h);
                  else drawTestPage(ctx, w, h);
                });
          const singleCopy = jobs === 1;
          const job = await encodePage({
            bits: packed.bits,
            width: packed.width,
            height: packed.height,
            stride: packed.stride,
            paper: paper.code,
            density,
            econo: toner,
            copies: singleCopy ? copies : 1,
          });
          setStatus("Sending raster job…");
          await sendJob(link, job);
          if (singleCopy) {
            setStatus("Sent to printer. The M1005 should pull a sheet now.");
            return;
          }
        }
      }
      setStatus("Sent to printer. The M1005 should pull a sheet now.");
    } catch (error) {
      if (linkRef.current && !linkRef.current.device.opened) {
        linkRef.current = null;
        setConnected(false);
      }
      setStatus(error instanceof Error ? error.message : "Print failed.");
    } finally {
      setBusy(false);
    }
  }

  const fileLabel = source.kind === "test" ? "Built-in test sheet" : source.name;
  const pageCount = source.kind === "pdf" ? source.pages : 1;
  const totalSheets = pageCount * copies;

  return (
    <main className="mx-auto flex min-h-screen w-full max-w-5xl flex-col px-4 pt-6 pb-28 sm:px-6 lg:pb-12">
      <header className="flex flex-wrap items-center justify-between gap-4 border-b border-line pb-5">
        <div className="flex items-center gap-3.5">
          <div className="flex size-11 items-center justify-center rounded-xl bg-graphite text-paper">
            <Printer className="size-5" aria-hidden="true" />
          </div>
          <div>
            <h1 className="text-xl font-bold tracking-tight text-ink">Noko Print</h1>
            <p className="text-sm text-muted">HP LaserJet M1005 · 600 DPI Monochrome · USB OTG</p>
          </div>
        </div>
        <div className="flex items-center gap-2">
          <span className="inline-flex items-center gap-2 rounded-full border border-line bg-paper px-3 py-1.5 text-xs font-semibold text-ink">
            <span
              className={`size-2 rounded-full ${connected ? "bg-ready" : "bg-muted/50"}`}
              aria-hidden="true"
            />
            {connected ? "Connected" : "USB Offline"}
          </span>
        </div>
      </header>

      <div className="mt-6 grid gap-6 lg:grid-cols-[1.25fr_0.95fr] lg:items-start">
        {/* Preview Stage */}
        <section
          className={`rounded-card border bg-paper p-4 transition-colors ${
            dragOver ? "border-graphite ring-2 ring-graphite/15" : "border-line"
          }`}
          onDragOver={(event) => {
            event.preventDefault();
            setDragOver(true);
          }}
          onDragLeave={() => setDragOver(false)}
          onDrop={(event) => {
            event.preventDefault();
            setDragOver(false);
            const dropped = event.dataTransfer.files?.[0];
            if (dropped) void onFile(dropped);
          }}
        >
          <div className="flex items-center justify-between gap-3 pb-3">
            <div className="flex min-w-0 items-center gap-2 text-sm font-semibold text-ink">
              <FileText className="size-4 shrink-0 text-muted" aria-hidden="true" />
              <span className="truncate">{fileLabel}</span>
            </div>
            <span className="shrink-0 rounded-md bg-bg px-2 py-0.5 text-xs font-semibold text-muted">
              {paper.label}
            </span>
          </div>

          <div className="rounded-xl border border-line bg-mat p-4 sm:p-6">
            <div className="mx-auto max-w-md overflow-hidden rounded-sm bg-paper shadow-sm ring-1 ring-black/5">
              <canvas ref={canvasRef} className="block h-auto w-full" />
            </div>
          </div>

          <div className="mt-4 flex flex-wrap items-center justify-between gap-3">
            <div className="flex flex-wrap gap-2">
              <button
                type="button"
                className="inline-flex h-10 items-center gap-2 rounded-lg bg-graphite px-4 text-sm font-semibold text-paper hover:opacity-90"
                onClick={() => fileRef.current?.click()}
              >
                <FileUp className="size-4" aria-hidden="true" />
                Open file
              </button>
              <button
                type="button"
                className="h-10 rounded-lg border border-line bg-bg px-3.5 text-sm font-semibold text-ink hover:bg-mat"
                onClick={() => {
                  setSource({ kind: "test" });
                  setPreviewPage(0);
                  setStatus("Test sheet ready.");
                }}
              >
                Test sheet
              </button>
            </div>

            {source.kind === "pdf" && source.pages > 1 ? (
              <div className="inline-flex items-center gap-1 rounded-lg border border-line bg-bg p-1">
                <button
                  type="button"
                  className="inline-flex size-8 items-center justify-center rounded-md text-ink hover:bg-paper disabled:opacity-35"
                  disabled={previewPage <= 0}
                  aria-label="Previous page"
                  onClick={() => setPreviewPage((page) => Math.max(0, page - 1))}
                >
                  <ChevronLeft className="size-4" />
                </button>
                <span className="px-2 text-xs font-semibold tabular-nums text-ink">
                  {previewPage + 1} / {source.pages}
                </span>
                <button
                  type="button"
                  className="inline-flex size-8 items-center justify-center rounded-md text-ink hover:bg-paper disabled:opacity-35"
                  disabled={previewPage >= source.pages - 1}
                  aria-label="Next page"
                  onClick={() => setPreviewPage((page) => Math.min(source.pages - 1, page + 1))}
                >
                  <ChevronRight className="size-4" />
                </button>
              </div>
            ) : null}

            <input
              ref={fileRef}
              className="sr-only"
              type="file"
              accept="application/pdf,image/*,text/plain,.pdf,.txt"
              onChange={(event) => {
                const file = event.target.files?.[0];
                if (file) void onFile(file);
                event.target.value = "";
              }}
            />
          </div>
        </section>

        {/* Controls Panel */}
        <aside className="grid gap-4">
          <section className="grid gap-4 rounded-card border border-line bg-paper p-5">
            <h2 className="text-xs font-bold tracking-widest text-muted uppercase">Job settings</h2>

            <label className="grid gap-1.5 text-sm font-semibold text-ink">
              Paper size
              <select
                className="h-11 rounded-lg border border-line bg-bg px-3 text-sm font-normal text-ink"
                value={paper.id}
                onChange={(event) => {
                  const next = PAPERS.find((item) => item.id === event.target.value);
                  if (next) setPaper(next);
                }}
              >
                {PAPERS.map((item) => (
                  <option key={item.id} value={item.id}>
                    {item.label}
                  </option>
                ))}
              </select>
            </label>

            <div className="grid gap-2">
              <div className="flex items-center justify-between text-sm font-semibold text-ink">
                <span>Print darkness</span>
                <span className="rounded-md bg-bg px-2 py-0.5 text-xs tabular-nums text-ink">
                  {density} / 5
                </span>
              </div>
              <input
                className="accent-graphite"
                type="range"
                min={1}
                max={5}
                value={density}
                onChange={(event) => setDensity(Number(event.target.value))}
              />
            </div>

            <div className="flex items-center justify-between border-t border-line pt-4">
              <div>
                <p className="text-sm font-semibold text-ink">Copies</p>
                <p className="text-xs text-muted">
                  {totalSheets} {totalSheets === 1 ? "sheet" : "sheets"} total
                </p>
              </div>
              <div className="inline-flex items-center rounded-lg border border-line bg-bg p-0.5">
                <button
                  type="button"
                  aria-label="Fewer copies"
                  className="inline-flex size-9 items-center justify-center rounded-md text-ink hover:bg-paper"
                  onClick={() => setCopies((n) => Math.max(1, n - 1))}
                >
                  <Minus className="size-4" />
                </button>
                <span className="w-9 text-center text-sm font-bold tabular-nums text-ink">{copies}</span>
                <button
                  type="button"
                  aria-label="More copies"
                  className="inline-flex size-9 items-center justify-center rounded-md text-ink hover:bg-paper"
                  onClick={() => setCopies((n) => Math.min(20, n + 1))}
                >
                  <Plus className="size-4" />
                </button>
              </div>
            </div>

            <label className="flex items-center justify-between border-t border-line pt-4 text-sm font-semibold text-ink">
              <div>
                <span>Toner saver</span>
                <p className="text-xs font-normal text-muted">Lighter draft output</p>
              </div>
              <input
                type="checkbox"
                className="size-4 accent-graphite"
                checked={toner}
                onChange={(event) => setToner(event.target.checked)}
              />
            </label>

            <div className="hidden gap-2 pt-2 lg:flex">
              <button
                type="button"
                className="inline-flex h-11 flex-1 items-center justify-center gap-2 rounded-lg border border-line bg-bg text-sm font-semibold text-ink hover:bg-mat disabled:opacity-50"
                onClick={() => void onConnect()}
                disabled={busy}
              >
                <Usb className="size-4" aria-hidden="true" />
                {connected ? "Reconnect" : "Connect"}
              </button>
              <button
                type="button"
                className="inline-flex h-11 flex-[1.4] items-center justify-center gap-2 rounded-lg bg-graphite text-sm font-semibold text-paper hover:opacity-90 disabled:opacity-50"
                onClick={() => void onPrint()}
                disabled={busy}
              >
                <Printer className="size-4" aria-hidden="true" />
                {busy ? "Sending…" : `Print ${totalSheets} ${totalSheets === 1 ? "sheet" : "sheets"}`}
              </button>
            </div>
          </section>

          <section className="rounded-card border border-line bg-paper p-4 text-xs leading-relaxed text-muted">
            <p className="font-semibold text-ink" role="status">
              {status}
            </p>
            {!usbAvailable() ? (
              <p className="mt-1">
                WebUSB is unavailable in this browser. Use Android Chrome or the native Noko Print APK.
              </p>
            ) : null}
          </section>
        </aside>
      </div>

      {/* Mobile Fixed Action Bar */}
      <div className="fixed inset-x-0 bottom-0 border-t border-line bg-paper/95 px-4 py-3 backdrop-blur lg:hidden">
        <div className="mx-auto flex max-w-5xl gap-2">
          <button
            type="button"
            className="inline-flex h-11 flex-1 items-center justify-center gap-2 rounded-lg border border-line bg-bg text-sm font-semibold text-ink disabled:opacity-50"
            onClick={() => void onConnect()}
            disabled={busy}
          >
            <Usb className="size-4" aria-hidden="true" />
            {connected ? "Connected" : "Connect"}
          </button>
          <button
            type="button"
            className="inline-flex h-11 flex-[1.5] items-center justify-center gap-2 rounded-lg bg-graphite text-sm font-semibold text-paper disabled:opacity-50"
            onClick={() => void onPrint()}
            disabled={busy}
          >
            <Printer className="size-4" aria-hidden="true" />
            {busy ? "Sending…" : `Print (${totalSheets})`}
          </button>
        </div>
      </div>
    </main>
  );
}
