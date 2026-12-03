"use client";

import { useState } from "react";
import { useFlashTimer } from "@/hooks/use-flash-timer";
import {
  FileText,
  FileImage,
  FileSpreadsheet,
  FileArchive,
  File,
  Download,
  Loader2,
} from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { EmptyState } from "@/components/empty-state";
import { Badge } from "@b2mash/ui/badge";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { VisibilityToggle } from "@/components/documents/visibility-toggle";
import { CustomerDocumentUpload } from "@/components/documents/customer-document-upload";
import { formatDate, formatFileSize } from "@/lib/format";
import { TrustLockedDownload } from "@/components/documents/trust-locked-download";
import { getDownloadUrl } from "@/app/(app)/org/[slug]/matters/[id]/actions";
import type { Document, DocumentStatus } from "@/lib/types";

// --- Helpers ---

function getFileIcon(contentType: string) {
  if (contentType.startsWith("image/")) return FileImage;
  if (contentType.includes("pdf")) return FileText;
  if (
    contentType.includes("spreadsheet") ||
    contentType.includes("excel") ||
    contentType.includes("csv")
  )
    return FileSpreadsheet;
  if (contentType.includes("zip") || contentType.includes("gzip") || contentType.includes("tar"))
    return FileArchive;
  return File;
}

const STATUS_BADGE: Record<
  DocumentStatus,
  { label: string; variant: "success" | "warning" | "destructive" }
> = {
  UPLOADED: { label: "Uploaded", variant: "success" },
  PENDING: { label: "Pending", variant: "warning" },
  FAILED: { label: "Failed", variant: "destructive" },
};

// --- Component ---

interface CustomerDocumentsPanelProps {
  documents: Document[];
  slug: string;
  customerId: string;
  canManage: boolean;
}

export function CustomerDocumentsPanel({
  documents,
  slug,
  customerId,
  canManage,
}: CustomerDocumentsPanelProps) {
  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2">
          <h2 className="font-semibold text-slate-900 dark:text-slate-100">Documents</h2>
          <span className="rounded-full bg-slate-200 px-2 py-0.5 text-xs text-slate-700 dark:bg-slate-800 dark:text-slate-300">
            {documents.length}
          </span>
        </div>
        {canManage && <CustomerDocumentUpload slug={slug} customerId={customerId} />}
      </div>

      {documents.length === 0 ? (
        <EmptyState
          variant="default"
          icon={FileText}
          title="No client documents yet"
          description={
            canManage
              ? "Upload your first document for this client."
              : "No documents have been uploaded for this client."
          }
          action={
            canManage ? <CustomerDocumentUpload slug={slug} customerId={customerId} /> : undefined
          }
        />
      ) : (
        <div className="rounded-lg border border-slate-200 dark:border-slate-800">
          <Table>
            <TableHeader>
              <TableRow className="border-slate-200 hover:bg-transparent dark:border-slate-800">
                <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                  File
                </TableHead>
                <TableHead className="hidden text-xs tracking-wide text-slate-600 uppercase sm:table-cell dark:text-slate-400">
                  Size
                </TableHead>
                <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                  Status
                </TableHead>
                <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                  Visibility
                </TableHead>
                <TableHead className="hidden text-xs tracking-wide text-slate-600 uppercase sm:table-cell dark:text-slate-400">
                  Uploaded
                </TableHead>
                <TableHead className="w-[60px]" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {documents.map((doc) => {
                const Icon = getFileIcon(doc.contentType);
                const statusBadge = STATUS_BADGE[doc.status];
                return (
                  <TableRow
                    key={doc.id}
                    className="border-slate-100 transition-colors hover:bg-slate-50 dark:border-slate-800/50 dark:hover:bg-slate-900"
                  >
                    <TableCell>
                      <div className="flex items-center gap-2">
                        <Icon className="size-4 shrink-0 text-slate-400 dark:text-slate-500" />
                        <span className="truncate text-sm font-medium text-slate-950 dark:text-slate-50">
                          {doc.fileName}
                        </span>
                      </div>
                    </TableCell>
                    <TableCell className="hidden sm:table-cell">
                      <span className="text-sm text-slate-600 dark:text-slate-400">
                        {formatFileSize(doc.size)}
                      </span>
                    </TableCell>
                    <TableCell>
                      <Badge variant={statusBadge.variant}>{statusBadge.label}</Badge>
                    </TableCell>
                    <TableCell>
                      {canManage ? (
                        <VisibilityToggle
                          documentId={doc.id}
                          visibility={doc.visibility}
                          slug={slug}
                          customerId={customerId}
                          disabled={doc.status !== "UPLOADED"}
                        />
                      ) : (
                        <span className="text-sm text-slate-600 dark:text-slate-400">
                          {doc.visibility === "SHARED" ? "Shared" : "Internal"}
                        </span>
                      )}
                    </TableCell>
                    <TableCell className="hidden sm:table-cell">
                      <span className="text-sm text-slate-600 dark:text-slate-400">
                        {doc.uploadedAt ? formatDate(doc.uploadedAt) : "\u2014"}
                      </span>
                    </TableCell>
                    <TableCell>
                      {doc.status === "UPLOADED" && (
                        <DownloadButton
                          documentId={doc.id}
                          fileName={doc.fileName}
                          containsTrustData={doc.containsTrustData}
                        />
                      )}
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        </div>
      )}
    </div>
  );
}

// --- Download button (inline client component) ---

interface DownloadButtonProps {
  documentId: string;
  fileName: string;
  /** G89-F52: prints trust money — disabled with a tooltip for a member without VIEW_TRUST. */
  containsTrustData?: boolean;
}

function DownloadButton({ documentId, fileName, containsTrustData }: DownloadButtonProps) {
  const [isLoading, setIsLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const flash = useFlashTimer();

  const handleDownload = async () => {
    setIsLoading(true);
    setError(null);

    const result = await getDownloadUrl(documentId);
    setIsLoading(false);

    if (!result.success || !result.presignedUrl) {
      setError(result.error ?? "Download failed.");
      flash(() => setError(null), 5000);
      return;
    }

    const a = document.createElement("a");
    a.href = result.presignedUrl;
    a.download = fileName;
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  return (
    <div className="flex items-center gap-1">
      <TrustLockedDownload containsTrustData={containsTrustData}>
        {(locked) => (
          <Button
            variant="ghost"
            size="icon"
            className="size-8"
            onClick={handleDownload}
            disabled={locked || isLoading}
          >
            {isLoading ? (
              <Loader2 className="size-4 animate-spin" />
            ) : (
              <Download className="size-4" />
            )}
            <span className="sr-only">Download {fileName}</span>
          </Button>
        )}
      </TrustLockedDownload>
      {error && <span className="text-destructive text-xs">{error}</span>}
    </div>
  );
}
