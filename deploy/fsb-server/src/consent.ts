const forbiddenFont = 'fonts.googleapis.com';

function escapeHtml(value: string): string {
  return value
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;');
}

export function clientDisplayName(clientId: string): string {
  try {
    return new URL(clientId).hostname;
  } catch {
    return 'unknown client';
  }
}

export function renderConsentPage(input: { displayName: string; action: string }): string {
  const name = escapeHtml(input.displayName);
  const action = escapeHtml(input.action);
  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Allow this connection</title>
  <style>
    body { margin: 0; background: #fffdfb; color: #1f1a17; font-family: system-ui, sans-serif; }
    main { max-width: 28rem; margin: 2rem auto; padding: 1.5rem; border: 1px solid #e7dfd8; border-radius: 18px; }
    button { background: #ff6b35; color: #fffdfb; border: 0; border-radius: 12px; padding: 0.75rem 1rem; }
  </style>
</head>
<body>
  <main>
    <h1>Allow this connection</h1>
    <p>${name} wants to use this phone.</p>
    <form method="post" action="${action}">
      <button type="submit">Allow</button>
    </form>
  </main>
</body>
</html>`;
}

export function consentPageAvoidsRemoteFonts(html: string): boolean {
  return !html.includes(forbiddenFont);
}
