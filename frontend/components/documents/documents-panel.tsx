"use client";

import { Fragment, useCallback, useEffect, useReducer, useRef, useState } from "react";
import { useFlashTimer } from "@/hooks/use-flash-timer";
import { useRouter, useSearchParams } from "next/navigation";
import {
  FileText,
  FileImage,
  FileSpreadsheet,
  FileArchive,
  File,
  Download,
  Loader2,
  ChevronDown,
  ChevronRight,
  Sparkles,
} from "lucide-react";
import { CommentSectionClient } from "@/components/comments/comment-section-client";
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
import { FileUploadZone } from "@/components/documents/file-upload-zone";
import {
  UploadProgressItem,
  type UploadItem,
  type UploadStatus,
} from "@/components/documents/upload-progress-item";
import { formatDate, formatFileSize } from "@/lib/format";
import { validateFile } from "@/lib/upload-validation";
import {
  initiateUpload,
  confirmUpload,
  cancelUpload,
  getDownloadUrl,
} from "@/app/(app)/org/[slug]/matters/[id]/actions";
import { cn } from "@/lib/utils";
import { createMessages } from "@/lib/messages";
import { ContractReviewButton, isReviewableDocument } from "@/components/ai/contract-review-button";
import { DraftingDialog } from "@/components/ai/drafting-dialog";
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from "@/components/ui/tooltip";
import { TrustLockedDownload } from "@/components/documents/trust-locked-download";
import type {
  Document,
  DocumentSource,
  DocumentStatus,
  DocumentScope,
  TemplateListResponse,
} from "@/lib/types";

// --- Upload state reducer ---

type UploadAction =
  | { type: "ADD"; items: UploadItem[] }
  | { type: "SET_STATUS"; id: string; status: UploadStatus; error?: string }
  | { type: "SET_PROGRESS"; id: string; progress: number }
  | {
      type: "SET_INIT_RESULT";
      id: string;
      documentId: string;
      presignedUrl: string;
    }
  | { type: "REMOVE"; id: string };

function uploadReducer(state: UploadItem[], action: UploadAction): UploadItem[] {
  switch (action.type) {
    case "ADD":
      return [...state, ...action.items];
    case "SET_STATUS":
      return state.map((item) =>
        item.id === action.id ? { ...item, status: action.status, error: action.error } : item
      );
    case "SET_PROGRESS":
      return state.map((item) =>
        item.id === action.id ? { ...item, progress: action.progress } : item
      );
    case "SET_INIT_RESULT":
      return state.map((item) =>
        item.id === action.id
          ? {
              ...item,
              documentId: action.documentId,
              presignedUrl: action.presignedUrl,
            }
          : item
      );
    case "REMOVE":
      return state.filter((item) => item.id !== action.id);
    default:
      return state;
  }
}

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

const SCOPE_BADGE: Record<
  DocumentScope,
  { label: string; variant: "neutral" | "default" | "lead" }
> = {
  ORG: { label: "Org", variant: "neutral" },
  PROJECT: { label: "Matter", variant: "default" },
  CUSTOMER: { label: "Client", variant: "lead" },
};

// Provenance label next to the file name. Only documents attached through a comment are labelled.
const SOURCE_LABEL: Partial<Record<DocumentSource, string>> = {
  COMMENT: "Comment",
};

// --- Component ---

interface DocumentsPanelProps {
  documents: Document[];
  projectId: string;
  slug: string;
  /** Show scope badge column (for mixed-scope views) */
  showScope?: boolean;
  /** Current user's member ID for comment authorship */
  currentMemberId?: string | null;
  /** Whether current user can manage comment visibility (admin/owner/lead) */
  canManageVisibility?: boolean;
  /** Whether AI is configured for this org (cold-start completed) */
  isAiConfigured?: boolean;
  /** Whether the current user can approve/reject AI gates (AI_REVIEW capability) */
  canReviewGates?: boolean;
  /** Whether the current user can invoke AI skills (AI_EXECUTE capability) */
  canExecuteAi?: boolean;
  /** Available document templates for AI drafting */
  templates?: TemplateListResponse[];
}

export function DocumentsPanel({
  documents,
  projectId,
  slug,
  showScope = false,
  currentMemberId,
  canManageVisibility = false,
  isAiConfigured = false,
  canReviewGates = false,
  canExecuteAi = false,
  templates = [],
}: DocumentsPanelProps) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { t } = createMessages("empty-states");
  const [uploads, dispatch] = useReducer(uploadReducer, []);
  const xhrMapRef = useRef<Map<string, XMLHttpRequest>>(new Map());
  const fileMapRef = useRef<Map<string, { file: File; mimeType: string }>>(new Map());
  // G88-M6: a document comment notification (?documentId=) opens with that document expanded.
  // Re-synced whenever the param changes, so a bell click for another document while already on
  // the Documents tab expands that document (adjust-state-during-render, no effect).
  const documentIdParam = searchParams?.get("documentId") ?? null;
  const [expandedDocId, setExpandedDocId] = useState<string | null>(documentIdParam);
  const [prevDocumentIdParam, setPrevDocumentIdParam] = useState<string | null>(documentIdParam);
  if (documentIdParam !== prevDocumentIdParam) {
    setPrevDocumentIdParam(documentIdParam);
    if (documentIdParam) setExpandedDocId(documentIdParam);
  }
  const [reviewDocId, setReviewDocId] = useState<string | null>(null);
  const [draftingOpen, setDraftingOpen] = useState(false);

  // Cleanup: abort all in-flight uploads on unmount
  useEffect(() => {
    const xhrMap = xhrMapRef.current;
    return () => {
      xhrMap.forEach((xhr) => xhr.abort());
      xhrMap.clear();
    };
  }, []);

  const processUpload = useCallback(
    async (item: UploadItem) => {
      const contentType = item.mimeType || item.file.type || "application/octet-stream";

      // Step 1: Initiate
      dispatch({ type: "SET_STATUS", id: item.id, status: "initiating" });
      const initResult = await initiateUpload(
        slug,
        projectId,
        item.file.name,
        contentType,
        item.file.size
      );

      if (!initResult.success || !initResult.documentId || !initResult.presignedUrl) {
        dispatch({
          type: "SET_STATUS",
          id: item.id,
          status: "error",
          error: initResult.error ?? "Failed to initiate upload.",
        });
        return;
      }

      dispatch({
        type: "SET_INIT_RESULT",
        id: item.id,
        documentId: initResult.documentId,
        presignedUrl: initResult.presignedUrl,
      });

      // Step 2: Upload to S3 via XHR
      dispatch({ type: "SET_STATUS", id: item.id, status: "uploading" });

      const uploadSuccess = await new Promise<boolean>((resolve) => {
        const xhr = new XMLHttpRequest();
        xhrMapRef.current.set(item.id, xhr);

        xhr.upload.onprogress = (e) => {
          if (e.lengthComputable) {
            dispatch({
              type: "SET_PROGRESS",
              id: item.id,
              progress: Math.round((e.loaded / e.total) * 100),
            });
          }
        };

        xhr.onload = () => {
          xhrMapRef.current.delete(item.id);
          if (xhr.status >= 200 && xhr.status < 300) {
            resolve(true);
          } else {
            dispatch({
              type: "SET_STATUS",
              id: item.id,
              status: "error",
              error: "Upload to storage failed.",
            });
            resolve(false);
          }
        };

        xhr.onerror = () => {
          xhrMapRef.current.delete(item.id);
          dispatch({
            type: "SET_STATUS",
            id: item.id,
            status: "error",
            error: "Network error during upload.",
          });
          resolve(false);
        };

        xhr.onabort = () => {
          xhrMapRef.current.delete(item.id);
          resolve(false);
        };

        xhr.open("PUT", initResult.presignedUrl!);
        xhr.setRequestHeader("Content-Type", contentType);
        xhr.send(item.file);
      });

      if (!uploadSuccess) {
        if (initResult.documentId) await cancelUpload(initResult.documentId);
        return;
      }

      // Step 3: Confirm
      dispatch({ type: "SET_STATUS", id: item.id, status: "confirming" });
      const confirmResult = await confirmUpload(slug, projectId, initResult.documentId);

      if (!confirmResult.success) {
        if (initResult.documentId) await cancelUpload(initResult.documentId);
        dispatch({
          type: "SET_STATUS",
          id: item.id,
          status: "error",
          error: confirmResult.error ?? "Failed to confirm upload.",
        });
        return;
      }

      dispatch({ type: "SET_STATUS", id: item.id, status: "complete" });
      router.refresh();
    },
    [slug, projectId, router]
  );

  const handleFilesSelected = useCallback(
    (files: File[]) => {
      const newItems: UploadItem[] = [];

      for (const file of files) {
        const validation = validateFile(file);
        const item: UploadItem = {
          id: crypto.randomUUID(),
          file,
          mimeType: validation.mimeType,
          status: validation.valid ? "validating" : "error",
          progress: 0,
          error: validation.valid ? undefined : validation.error,
        };
        newItems.push(item);
      }

      // Store files in ref for retry access without stale closures
      for (const item of newItems) {
        fileMapRef.current.set(item.id, {
          file: item.file,
          mimeType: item.mimeType || item.file.type || "application/octet-stream",
        });
      }

      dispatch({ type: "ADD", items: newItems });

      // Start uploads for valid files
      for (const item of newItems) {
        if (item.status !== "error") {
          processUpload(item);
        }
      }
    },
    [processUpload]
  );

  const handleRetry = useCallback(
    (id: string) => {
      const entry = fileMapRef.current.get(id);
      if (!entry) return;
      dispatch({
        type: "SET_STATUS",
        id,
        status: "validating",
        error: undefined,
      });
      dispatch({ type: "SET_PROGRESS", id, progress: 0 });
      processUpload({
        id,
        file: entry.file,
        mimeType: entry.mimeType,
        status: "validating",
        progress: 0,
      });
    },
    [processUpload]
  );

  const handleRemove = useCallback((id: string) => {
    const xhr = xhrMapRef.current.get(id);
    if (xhr) {
      xhr.abort();
      xhrMapRef.current.delete(id);
    }
    fileMapRef.current.delete(id);
    dispatch({ type: "REMOVE", id });
  }, []);

  const draftDisabledReason = !isAiConfigured
    ? "Connect an Anthropic API key in Settings > AI to use this feature."
    : !canExecuteAi
      ? "You do not have permission to invoke AI skills."
      : templates.filter((t) => t.active).length === 0
        ? "Create a document template first."
        : null;

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h2 className="font-semibold text-slate-900 dark:text-slate-100">Documents</h2>
        {draftDisabledReason ? (
          <TooltipProvider>
            <Tooltip>
              <TooltipTrigger asChild>
                <span tabIndex={0}>
                  <Button variant="accent" size="sm" disabled>
                    <Sparkles className="mr-1.5 size-3.5" />
                    Draft with AI
                  </Button>
                </span>
              </TooltipTrigger>
              <TooltipContent>
                <p>{draftDisabledReason}</p>
              </TooltipContent>
            </Tooltip>
          </TooltipProvider>
        ) : (
          <Button variant="accent" size="sm" onClick={() => setDraftingOpen(true)}>
            <Sparkles className="mr-1.5 size-3.5" />
            Draft with AI
          </Button>
        )}
      </div>

      <DraftingDialog
        projectId={projectId}
        slug={slug}
        isOpen={draftingOpen}
        onClose={() => setDraftingOpen(false)}
        templates={templates}
        canReviewGates={canReviewGates}
      />

      {documents.length === 0 && uploads.length === 0 ? (
        <EmptyState
          variant="default"
          icon={FileText}
          title={t("documents.list.heading")}
          description={t("documents.list.description")}
        />
      ) : (
        <div className="rounded-lg border border-slate-200 dark:border-slate-800">
          <Table>
            <TableHeader>
              <TableRow className="border-slate-200 hover:bg-transparent dark:border-slate-800">
                <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                  File
                </TableHead>
                <TableHead className="hidden text-xs tracking-wide text-slate-600 uppercase xl:table-cell dark:text-slate-400">
                  Size
                </TableHead>
                {showScope && (
                  <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                    Scope
                  </TableHead>
                )}
                <TableHead className="text-xs tracking-wide text-slate-600 uppercase dark:text-slate-400">
                  Status
                </TableHead>
                <TableHead className="hidden text-xs tracking-wide text-slate-600 uppercase xl:table-cell dark:text-slate-400">
                  Uploaded
                </TableHead>
                <TableHead className="w-[100px]" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {documents.map((doc) => {
                const Icon = getFileIcon(doc.contentType);
                const statusBadge = STATUS_BADGE[doc.status];
                const scopeBadge = doc.scope ? SCOPE_BADGE[doc.scope] : null;
                const sourceLabel = doc.source ? SOURCE_LABEL[doc.source] : undefined;
                const isExpanded = expandedDocId === doc.id;
                const colSpan = showScope ? 6 : 5;
                return (
                  <Fragment key={doc.id}>
                    <TableRow
                      className={cn(
                        "border-slate-100 transition-colors hover:bg-slate-50 dark:border-slate-800/50 dark:hover:bg-slate-900",
                        isExpanded && "bg-slate-50/50 dark:bg-slate-900/50"
                      )}
                    >
                      {/* G89-F15: w-full + max-w-0 lets the file name's truncate take effect
                          (otherwise the nowrap cell grew the table to 938 px in a 654 px card).
                          A truncated name shows in full on hover (title) and wraps on keyboard
                          focus; the button's accessible name carries it too. */}
                      <TableCell className="w-full max-w-0">
                        <div className="flex min-w-0 items-center gap-2">
                          <button
                            type="button"
                            className="group flex min-w-0 items-center gap-1.5 text-left"
                            onClick={() => setExpandedDocId(isExpanded ? null : doc.id)}
                            aria-expanded={isExpanded}
                            aria-label={`${isExpanded ? "Collapse" : "Expand"} comments for ${doc.fileName}`}
                            title={doc.fileName}
                          >
                            {isExpanded ? (
                              <ChevronDown className="size-3.5 shrink-0 text-slate-400" />
                            ) : (
                              <ChevronRight className="size-3.5 shrink-0 text-slate-400" />
                            )}
                            <Icon className="size-4 shrink-0 text-slate-400 dark:text-slate-500" />
                            <span className="truncate text-sm font-medium text-slate-950 group-focus-visible:wrap-anywhere group-focus-visible:whitespace-normal dark:text-slate-50">
                              {doc.fileName}
                            </span>
                          </button>
                          {sourceLabel && (
                            <Badge variant="neutral" className="shrink-0">
                              {sourceLabel}
                            </Badge>
                          )}
                        </div>
                        {/* Size and Uploaded columns show from xl; below it they ride here */}
                        <p
                          className="mt-0.5 truncate pl-[2.625rem] text-xs text-slate-500 xl:hidden dark:text-slate-400"
                          data-testid="document-meta-compact"
                        >
                          {formatFileSize(doc.size)} ·{" "}
                          {doc.uploadedAt ? formatDate(doc.uploadedAt) : "\u2014"}
                        </p>
                      </TableCell>
                      <TableCell className="hidden xl:table-cell">
                        <span className="text-sm text-slate-600 dark:text-slate-400">
                          {formatFileSize(doc.size)}
                        </span>
                      </TableCell>
                      {showScope && (
                        <TableCell>
                          {scopeBadge ? (
                            <Badge variant={scopeBadge.variant}>{scopeBadge.label}</Badge>
                          ) : (
                            <span className="text-sm text-slate-400">{"\u2014"}</span>
                          )}
                        </TableCell>
                      )}
                      <TableCell>
                        <Badge variant={statusBadge.variant}>{statusBadge.label}</Badge>
                      </TableCell>
                      <TableCell className="hidden xl:table-cell">
                        <span className="text-sm text-slate-600 dark:text-slate-400">
                          {doc.uploadedAt ? formatDate(doc.uploadedAt) : "\u2014"}
                        </span>
                      </TableCell>
                      <TableCell>
                        <div className="flex items-center gap-1">
                          {doc.status === "UPLOADED" && (
                            <DownloadButton
                              documentId={doc.id}
                              fileName={doc.fileName}
                              containsTrustData={doc.containsTrustData}
                            />
                          )}
                          {canExecuteAi && isReviewableDocument(doc.contentType, doc.status) && (
                            <Button
                              variant="ghost"
                              size="icon"
                              className="size-8"
                              onClick={() => setReviewDocId(reviewDocId === doc.id ? null : doc.id)}
                              aria-label={`Review ${doc.fileName} with AI`}
                            >
                              <Sparkles className="size-4 text-teal-600 dark:text-teal-400" />
                            </Button>
                          )}
                        </div>
                      </TableCell>
                    </TableRow>
                    {/* AI Contract Review expandable panel */}
                    {isReviewableDocument(doc.contentType, doc.status) &&
                      reviewDocId === doc.id && (
                        <TableRow className="border-slate-100 dark:border-slate-800/50">
                          <TableCell
                            colSpan={colSpan}
                            className="bg-slate-50/30 px-6 py-4 dark:bg-slate-900/30"
                          >
                            <ContractReviewButton
                              documentId={doc.id}
                              projectId={projectId}
                              slug={slug}
                              isAiConfigured={isAiConfigured}
                              canExecuteAi={canExecuteAi}
                              canReviewGates={canReviewGates}
                            />
                          </TableCell>
                        </TableRow>
                      )}
                    {isExpanded && (
                      <TableRow className="border-slate-100 dark:border-slate-800/50">
                        <TableCell
                          colSpan={colSpan}
                          className="bg-slate-50/30 px-6 py-4 dark:bg-slate-900/30"
                        >
                          <CommentSectionClient
                            projectId={projectId}
                            entityType="DOCUMENT"
                            entityId={doc.id}
                            orgSlug={slug}
                            currentMemberId={currentMemberId ?? ""}
                            canManageVisibility={canManageVisibility}
                          />
                        </TableCell>
                      </TableRow>
                    )}
                  </Fragment>
                );
              })}
            </TableBody>
          </Table>
        </div>
      )}

      {uploads.length > 0 && (
        <div className="space-y-2">
          {uploads.map((item) => (
            <UploadProgressItem
              key={item.id}
              item={item}
              onRetry={handleRetry}
              onRemove={handleRemove}
            />
          ))}
        </div>
      )}

      <FileUploadZone onFilesSelected={handleFilesSelected} />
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
