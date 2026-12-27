// SPDX-License-Identifier: GPL-3.0-only
// Simplified from Read Frog contributors' host/dom/traversal.ts and
// host/translate/dom/paragraph-segmentation.ts for Vela's WebView.
(function (id, bilingual = false) {
    if (!document.body) return [];
    const entries = [];
    const undo = [];
    const skip = 'script,style,noscript,template,svg,math,canvas,iframe,pre,code,kbd,samp,form,input,textarea,select,button,[hidden],[aria-hidden="true"],[translate="no"],.notranslate';
    let run = '', anchor = null, size = 0;
    const full = () => entries.length >= 500 || size >= 60000;

    // Bilingual mode groups inline descendants. Replacement keeps links and formatting in place.
    function flush() {
        const text = run.replace(/[^\S\n]+/g, ' ').trim();
        if (anchor && /[a-zA-Z\u00c0-\uffef]/.test(text)) {
            // Long paragraphs can span requests, but get just one translation block.
            const paragraph = { anchor, text, original: anchor.data, parts: [] };
            let offset = 0;
            while (offset < text.length && !full()) {
                let end = Math.min(text.length, offset + 3000, offset + 60000 - size);
                if (end < text.length) {
                    const space = text.lastIndexOf(' ', end);
                    if (space > offset + 1500) end = space;
                    if (/[\uD800-\uDBFF]/.test(text[end - 1])) end--;
                }
                if (end === offset) break;
                entries.push({ paragraph, text: text.slice(offset, end).trim(), end: end === text.length });
                size += end - offset;
                offset = end;
            }
        }
        run = '';
        anchor = null;
    }

    function walk(node) {
        if (full()) return;
        if (node.nodeType === Node.TEXT_NODE) {
            run += node.data.replace(/\s+/g, ' ');
            if (node.data.trim()) anchor = node;
            if (!bilingual) flush();
            return;
        }
        if (node.nodeType !== Node.ELEMENT_NODE || node.matches(skip) || node.isContentEditable || node.matches('[contenteditable]:not([contenteditable="false"])')) return;
        const style = getComputedStyle(node);
        if (style.display === 'none' || style.visibility === 'hidden') return;
        if (node.tagName === 'BR') { if (bilingual) run += '\n'; return; }
        const block = !['inline', 'inline-block', 'contents', 'inline-flex'].includes(style.display);
        if (block) flush();
        for (const child of node.childNodes) {
            if (full()) break;
            walk(child);
        }
        if (block) flush();
        else if (anchor && node.contains(anchor)) anchor = node;
    }

    walk(document.body);
    flush();
    if (!entries.length) return [];
    let pos = 0;
    window.__velaTranslation = function (token, results) {
        if (token !== id) return;
        if (!results) {
            undo.forEach(restore => restore());
            delete window.__velaTranslation;
            return;
        }
        for (const result of results) {
            const entry = entries[pos++];
            const paragraph = entry.paragraph;
            paragraph.parts.push(result);
            if (!entry.end || !paragraph.anchor.isConnected) continue;
            const translated = paragraph.parts.join(' ');
            if (translated.trim() === paragraph.text) continue;
            if (!bilingual) {
                const { anchor, original } = paragraph;
                // A live page may change this text while the network request is in flight.
                if (anchor.data !== original) continue;
                const replacement = original.replace(original.trim(), () => translated.trim());
                anchor.data = replacement;
                undo.push(() => {
                    if (anchor.data === replacement) anchor.data = original;
                });
                continue;
            }
            const el = document.createElement('span');
            el.className = 'notranslate';
            el.dir = 'auto';
            el.style.cssText = 'display:block;margin:.35em 0;white-space:pre-line;overflow-wrap:anywhere;opacity:.86';
            el.textContent = translated;
            paragraph.anchor.after(el);
            undo.push(() => el.remove());
        }
    };
    return entries.map(entry => entry.text);
})
