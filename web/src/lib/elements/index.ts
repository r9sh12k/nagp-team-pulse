/**
 * TeamPulse widgets as standard custom elements, for other internal apps (case study: "reusable web
 * components for leaderboard tables, progress rings, progress cards, and trend charts").
 * Built with `npm run build:elements`; consumers load teampulse-elements.js and tokens.css.
 * The SPA uses the same Svelte components directly, so there is one implementation.
 */
import './TpProgressRing.svelte';
import './TpProgressCard.svelte';
import './TpTrendChart.svelte';
import './TpLeaderboardTable.svelte';
