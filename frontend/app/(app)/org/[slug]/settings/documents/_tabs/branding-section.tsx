"use client";

import { useState, useRef } from "react";
import { useFlashTimer } from "@/hooks/use-flash-timer";
import { Upload, X, Palette } from "lucide-react";
import { Button } from "@b2mash/ui/button";
import { Input } from "@b2mash/ui/input";
import { Label } from "@b2mash/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { SettingsSection } from "@/components/settings/settings-section";
import type { OrgSettings } from "@/lib/types";

interface BrandingSectionProps {
  settings: OrgSettings;
  onUploadLogo: (file: File) => Promise<{ success: boolean; error?: string }>;
  onDeleteLogo: () => Promise<{ success: boolean; error?: string }>;
  onSaveBranding: (
    brandColor: string,
    footerText: string
  ) => Promise<{ success: boolean; error?: string }>;
}

const HEX_COLOR_REGEX = /^#[0-9a-fA-F]{6}$/;

export function BrandingSection({
  settings,
  onUploadLogo,
  onDeleteLogo,
  onSaveBranding,
}: BrandingSectionProps) {
  const [brandColor, setBrandColor] = useState(settings.brandColor ?? "#000000");
  const [footerText, setFooterText] = useState(settings.documentFooterText ?? "");
  const [logoUrl, setLogoUrl] = useState(settings.logoUrl ?? null);
  const [isUploading, setIsUploading] = useState(false);
  const [isSaving, setIsSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const flash = useFlashTimer();
  const fileRef = useRef<HTMLInputElement>(null);

  const colorValid = HEX_COLOR_REGEX.test(brandColor);

  async function handleFileChange(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;

    if (file.size > 2 * 1024 * 1024) {
      setError("Logo file must be under 2 MB.");
      return;
    }

    setIsUploading(true);
    setError(null);

    try {
      const result = await onUploadLogo(file);
      if (result.success) {
        // Force a visual update — the URL will be refreshed on next page load
        setLogoUrl(URL.createObjectURL(file));
        setSuccess("Logo uploaded successfully.");
        flash(() => setSuccess(null), 3000);
      } else {
        setError(result.error ?? "Failed to upload logo.");
      }
    } catch {
      setError("An unexpected error occurred.");
    } finally {
      setIsUploading(false);
      if (fileRef.current) fileRef.current.value = "";
    }
  }

  async function handleDeleteLogo() {
    setIsUploading(true);
    setError(null);

    try {
      const result = await onDeleteLogo();
      if (result.success) {
        setLogoUrl(null);
        setSuccess("Logo removed.");
        flash(() => setSuccess(null), 3000);
      } else {
        setError(result.error ?? "Failed to remove logo.");
      }
    } catch {
      setError("An unexpected error occurred.");
    } finally {
      setIsUploading(false);
    }
  }

  async function handleSave() {
    if (!colorValid) {
      setError("Brand color must be a valid hex color (e.g., #1a2b3c).");
      return;
    }

    setIsSaving(true);
    setError(null);

    try {
      const result = await onSaveBranding(brandColor, footerText);
      if (result.success) {
        setSuccess("Branding settings saved.");
        flash(() => setSuccess(null), 3000);
      } else {
        setError(result.error ?? "Failed to save branding settings.");
      }
    } catch {
      setError("An unexpected error occurred.");
    } finally {
      setIsSaving(false);
    }
  }

  return (
    <SettingsSection
      title={
        <span className="inline-flex items-center gap-2">
          <Palette className="text-muted-foreground size-5" />
          Branding
        </span>
      }
      description="Customize your organization's branding for generated documents."
      status={
        (error || success) && (
          <>
            {error && <p className="text-destructive">{error}</p>}
            {success && <p className="text-teal-600">{success}</p>}
          </>
        )
      }
      footer={
        <Button onClick={handleSave} disabled={isSaving || !colorValid}>
          {isSaving ? "Saving..." : "Save Branding"}
        </Button>
      }
    >
      <div className="space-y-6">
        {/* Logo */}
        <div className="space-y-3">
          <Label>Logo</Label>
          <div className="flex items-center gap-4">
            {logoUrl ? (
              <div className="relative">
                {/* eslint-disable-next-line @next/next/no-img-element */}
                <img
                  src={logoUrl}
                  alt="Organization logo"
                  className="size-16 rounded-lg border object-contain"
                />
                <button
                  type="button"
                  onClick={handleDeleteLogo}
                  disabled={isUploading}
                  className="absolute -top-2 -right-2 rounded-full bg-slate-950 p-0.5 text-white hover:bg-slate-700 dark:bg-slate-50 dark:text-slate-950 dark:hover:bg-slate-300"
                >
                  <X className="size-3" />
                </button>
              </div>
            ) : (
              <div className="flex size-16 items-center justify-center rounded-lg border-2 border-dashed border-slate-300 dark:border-slate-700">
                <Upload className="text-muted-foreground size-6" />
              </div>
            )}
            <div>
              <input
                ref={fileRef}
                type="file"
                accept="image/png,image/jpeg,image/svg+xml"
                onChange={handleFileChange}
                className="hidden"
                id="logo-upload"
              />
              <Button
                variant="soft"
                size="sm"
                onClick={() => fileRef.current?.click()}
                disabled={isUploading}
              >
                {isUploading ? "Uploading..." : "Upload Logo"}
              </Button>
              <p className="text-muted-foreground mt-1 text-xs">PNG, JPG, or SVG. Max 2 MB.</p>
            </div>
          </div>
        </div>

        {/* Brand Color */}
        <div className="space-y-2">
          <Label htmlFor="brand-color">Brand Color</Label>
          <div className="flex items-center gap-3">
            <input
              type="color"
              value={brandColor}
              onChange={(e) => setBrandColor(e.target.value)}
              className="size-9 cursor-pointer rounded border"
            />
            <Input
              id="brand-color"
              value={brandColor}
              onChange={(e) => setBrandColor(e.target.value)}
              placeholder="#000000"
              className="max-w-32 font-mono"
            />
            {!colorValid && brandColor && (
              <span className="text-destructive text-xs">Must be a valid hex color</span>
            )}
          </div>
        </div>

        {/* Footer Text */}
        <div className="space-y-2">
          <Label htmlFor="footer-text">Document Footer Text</Label>
          <Textarea
            id="footer-text"
            value={footerText}
            onChange={(e) => setFooterText(e.target.value)}
            placeholder="Text that appears at the bottom of generated documents..."
            rows={3}
            maxLength={500}
          />
          <p className="text-muted-foreground text-xs">{footerText.length}/500 characters</p>
        </div>
      </div>
    </SettingsSection>
  );
}
