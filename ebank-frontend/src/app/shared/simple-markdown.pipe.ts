import { Pipe, PipeTransform } from '@angular/core';

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function inline(text: string): string {
  return text
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/(^|[^*])\*([^*\s][^*]*)\*/g, '$1<em>$2</em>');
}

function isTableSeparator(line: string): boolean {
  return /^\s*\|?\s*:?-{2,}:?\s*(\|\s*:?-{2,}:?\s*)*\|?\s*$/.test(line);
}

function cells(line: string): string[] {
  return line.trim().replace(/^\|/, '').replace(/\|$/, '').split('|').map((c) => inline(c.trim()));
}

/**
 * Mini rendu Markdown (gras, italique, code, titres, listes, tableaux) pour les reponses du LLM.
 * Le texte est d'abord echappe : aucun HTML venant du modele n'est interprete.
 */
@Pipe({ name: 'simpleMarkdown' })
export class SimpleMarkdownPipe implements PipeTransform {
  transform(value: string | null | undefined): string {
    if (!value) return '';
    const lines = escapeHtml(value).split(/\r?\n/);
    const html: string[] = [];
    let list: 'ul' | 'ol' | null = null;
    const closeList = () => {
      if (list) {
        html.push(`</${list}>`);
        list = null;
      }
    };

    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];
      if (line.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1])) {
        closeList();
        const head = cells(line);
        i += 2;
        const rows: string[][] = [];
        while (i < lines.length && lines[i].includes('|') && lines[i].trim() !== '') {
          rows.push(cells(lines[i]));
          i++;
        }
        i--;
        html.push(
          '<div class="table-responsive"><table class="table table-sm md-table"><thead><tr>' +
            head.map((h) => `<th>${h}</th>`).join('') +
            '</tr></thead><tbody>' +
            rows.map((r) => '<tr>' + r.map((c) => (isNumeric(c) ? `<td class="md-num">${c}</td>` : `<td>${c}</td>`)).join('') + '</tr>').join('') +
            '</tbody></table></div>',
        );
        continue;
      }
      const heading = /^(#{1,4})\s+(.*)$/.exec(line);
      const bullet = /^\s*[-*•]\s+(.*)$/.exec(line);
      const ordered = /^\s*\d+[.)]\s+(.*)$/.exec(line);
      if (heading) {
        closeList();
        html.push(`<p class="md-heading">${inline(heading[2])}</p>`);
      } else if (bullet || ordered) {
        const kind = bullet ? 'ul' : 'ol';
        if (list !== kind) {
          closeList();
          html.push(`<${kind}>`);
          list = kind;
        }
        html.push(`<li>${inline((bullet ?? ordered)![1])}</li>`);
      } else if (line.trim() === '') {
        closeList();
      } else {
        closeList();
        html.push(`<p>${inline(line)}</p>`);
      }
    }
    closeList();
    return html.join('');
  }
}

/** Montant ou nombre (« 14 280,00 », « 24500.00 MAD », « -300 ») : jamais coupe au milieu des chiffres. */
function isNumeric(cell: string): boolean {
  return /^[-+−]?\d[\d\s\u00a0\u202f.,]*(\s?(MAD|EUR|USD|%))?$/.test(cell.replace(/<[^>]+>/g, '').trim());
}
