// Static SPA (S3 + CloudFront): no server rendering, nothing prerendered — all data is per-user via the BFF.
export const ssr = false;
export const prerender = false;
export const trailingSlash = 'never';
