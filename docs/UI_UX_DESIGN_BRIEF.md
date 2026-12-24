# AeroNavis | Android and web design brief

## Visual system

Use white and #F8FAFC surfaces, #0F172A text, #1D4ED8 primary actions with white text, and #166534, #92400E and #B91C1C status text on white. Pair each status with words and an outlined icon. Keep a solid backing behind instructions over changing imagery. Test normal text at 4.5:1, large text and essential controls at 3:1, plus visible keyboard focus under [WCAG 2.2 AA](https://www.w3.org/TR/WCAG22/).

Use system typography, tabular distances, an 8-point spacing scale and rectangular controls with 8 px corners. Target 48 dp Android and 48 CSS px web touch areas. Use authentic field photography with permission or original route diagrams. Avoid purple gradients, pill buttons, emoji icons, animated cursors, scroll effects, synthetic stock imagery, generic promotional copy and em dashes. Exclude fabricated reviews, customer counters and unverified metrics. Remove template branding including optional AI badges. Preserve required licenses and attribution.

## Android screens

| Screen | Hierarchy and interaction |
|---|---|
| Home | Local map first. Show region and readiness above a bottom search sheet. Primary action is Choose region or Plan route. |
| Region manager | Show extent, language, source date, installed size, progress and free space. Offer Resume, Verify, Update and Delete as applicable. |
| Route preview | Show start, destination, distance and first maneuvers. Start guidance is primary. Only offer approved online 3D while parked. |
| Setup | Explain precise location when needed. Show mount checklist and stationary progress. Announce retry and success. |
| Driving | Large next maneuver and distance at top, route and location in centre, status and Stop at bottom. Show a patterned uncertainty area with outline at map scale. Remove exact turn countdown when unreliable. |
| Diagnostics | Parked view of fix age, observed IMU rate, satellites used, signal quality, mount and heat. Explain unknown readings. |
| Summary and settings | Separate tracked, estimated and missing intervals. Show history preference, delete action, privacy, terms and offline attribution. |

Support portrait, landscape, insets, large fonts, TalkBack and sunlight. Announce significant status changes once. Keep controls reachable without covering attribution. Avoid modal prompts and settings tasks while driving. Respect reduced motion.

## Public site specification

Future routes and copy below are planning drafts. Publish only after the content matches released behavior.

| Route | Unique title | Meta description | Primary action |
|---|---|---|---|
| / | AeroNavis • Offline car navigation for Android | Learn how downloaded maps work without mobile data and when guidance pauses if satellite signals fade. | See how offline navigation works |
| /offline/ | Prepare an offline route • AeroNavis | Check phone support, download a region and test search and routing before leaving coverage. | Check device requirements |
| /contact/ | Contact AeroNavis support | Ask about map coverage, report a problem or request help with your data. | Send message |
| /privacy/ | Privacy policy • AeroNavis | Review location use, local history, optional analytics and your data choices. | Manage cookie choices |
| /terms/ | Terms and conditions • AeroNavis | Read the conditions for using downloaded maps, navigation estimates and optional services. | Contact support |
| Unknown path | Page not found • AeroNavis | This address is unavailable. Return home or open the offline guide. | Return home |

**Hero draft**

> Plan your drive before mobile coverage ends.
>
> Download a region to search and route offline. If your phone loses satellite position, AeroNavis shows when directions are uncertain.

Link the hero action to /offline/ and the guide action to its device requirements section. Use a clickable logo linking home. Keep only working Guide and Contact items in the main navigation. At narrow widths use a labelled Menu button with expanded state, Escape, predictable tab order and focus return. Footer links to Contact, Privacy, Terms, cookie settings and required credits. Use the actual rights holder and current publication year with an annual rollover test. Link verified phone and email using tel and mailto. Omit unverified details and unavailable actions.

## Policy page drafts for review

### Privacy policy

AeroNavis uses precise location and motion readings to estimate your position during guidance. You can browse a downloaded map without granting location access. Stop guidance to end live tracking. Trip history is off by default. If you enable it, summaries stay on your phone for up to 30 days. Delete them earlier in Settings. Research recording and export require a separate choice.

Downloading a region exposes your network address and requested region to the distributor. Optional online imagery contacts its provider. Contact requests include the reply address and message you submit. Avoid sending trip traces. You can decline optional analytics or change your choice in the footer.

Before publication verify the operator, contact channel, processors, purposes, data categories, lawful bases where applicable, retention by service, transfers, minors, rights requests, complaints, effective date and change notices. Audit actual SDK traffic and server logs. Include offline copies of applicable notices in the app.

### Terms and conditions

Prepare your route while parked. Follow road signs, closures and local driving rules. Maps may be outdated. A downloaded region supports planning without mobile data, but position estimates can drift when satellite signals are weak. Directions may pause. Do not rely on the app for emergency response.

Use downloaded materials within their license terms. Keep map credits intact. Online imagery depends on network access, provider availability and supported coverage. Contact support to report an error.

Before publication confirm the contracting party, eligibility, applicable licenses and provider terms, acceptable use, changes, suspension, warranties, liability subject to consumer rights, dispute process, governing law and effective date. Obtain jurisdiction-specific review of both pages. Do not publish these editorial notes.

## Website release checks

| ID | Required behavior and test |
|---|---|
| WEB-01 | Verify domain control, choose one canonical HTTPS host, redirect HTTP and aliases preserving paths, renew certificates and check mixed content. Enable HSTS after HTTPS verification. Keep private credentials out of bundles, source maps and repositories. Restrict public SDK keys by API and app identity per [Google guidance](https://developers.google.com/maps/api-security-best-practices). |
| WEB-02 | Provide a first-visit consent banner with equally accessible Accept optional, Reject optional and Settings. Block optional cookies, pixels and analytics until consent. Save version and choices, allow withdrawal and retest network traffic. Track aggregate guide opens and accepted submissions only. Scrub query strings, coordinates, identifiers and message bodies from monitoring. Test a synthetic error through alert delivery. |
| WEB-03 | Require labelled reply email and message. Validate format, trimmed length and size on client and server using [OWASP guidance](https://cheatsheetseries.owasp.org/cheatsheets/Input_Validation_Cheat_Sheet.html). Add rate limits, accessible bot checks, honeypot, duplicate protection and CSRF controls where applicable. Focus the first invalid field. Preserve input on failure. Announce “Message received” only after acceptance, otherwise “Message could not be sent. Try again.” |
| WEB-04 | Add a favicon, touch icon, canonical URLs, sharing metadata and compressed branded 1200 × 630 social previews with absolute HTTPS URLs and alt text. Include only canonical indexable pages in sitemap.xml. Reference it in robots.txt. Serve a useful custom HTTP 404 with noindex. Check previews, redirects and status codes. |
| WEB-05 | Serve responsive AVIF/WebP with fallback, explicit dimensions and lazy loading below the fold. Prioritize the hero image. Cache fingerprinted files, compress text and defer optional scripts. No map SDK on marketing pages. Target ≤ 500 KB initial compressed transfer and ≤ 75 KB JS. Measure mobile [Core Web Vitals](https://web.dev/articles/vitals) at p75 with LCP ≤ 2.5 s, INP ≤ 200 ms and CLS ≤ 0.1. Report lab tests separately until field data exists. |
| WEB-06 | Test every route including policies, errors and the open menu at 320, 360, 390, 768 and 1280 CSS px, landscape, keyboard, screen reader and zoom. Wrap long URLs and labels, allow flexible columns and constrain media. Fix overflow at its source. Verify no horizontal page scrolling. |
| WEB-07 | Crawl internal links, anchors, footer, metadata assets and external destinations. Exercise every button and form state with Playwright and manual phone checks. Remove dead navigation, placeholder content and empty links. Recheck after redirects, year changes and each release. |
