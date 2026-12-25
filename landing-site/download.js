// 运行时从 GitHub Releases 读取最新 APK 的地址、版本与大小。
// 请求失败时保留 index.html 里的静态链接（releases/latest/download/SitRight.apk）。
const REPO = "MangoFisher/SitRight";
const ASSET = "SitRight.apk";

function formatSize(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) return "";
  const mb = bytes / 1024 / 1024;
  return mb >= 1 ? `${mb.toFixed(1)} MB` : `${Math.max(1, Math.round(bytes / 1024))} KB`;
}

async function loadLatestRelease() {
  const res = await fetch(`https://api.github.com/repos/${REPO}/releases/latest`, {
    headers: { Accept: "application/vnd.github+json" },
  });
  if (!res.ok) return;

  const release = await res.json();
  if (release.draft || release.prerelease) return;

  const asset = Array.isArray(release.assets)
    ? release.assets.find((item) => item.name === ASSET)
    : null;
  if (!asset) return;

  if (asset.browser_download_url) {
    document.querySelectorAll("[data-download-apk]").forEach((link) => {
      link.href = asset.browser_download_url;
    });
  }

  const isEN = document.documentElement.lang.startsWith("en");
  const meta = [];
  if (release.tag_name) meta.push(isEN ? `Latest ${release.tag_name}` : `最新 ${release.tag_name}`);
  const size = formatSize(asset.size);
  if (size) meta.push(size);
  meta.push(isEN ? "Android 10 or later" : "Android 10 及以上", "APK");
  document.querySelectorAll("[data-download-meta]").forEach((el) => {
    el.textContent = meta.join(" · ");
  });
}

loadLatestRelease().catch(() => {});
