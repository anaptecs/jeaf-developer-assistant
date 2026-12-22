/*
 * Comments inside of the changes. The page only contains the lines, everything else is set by update().
 * Actions are sent to Eclipse by opening an address that is never loaded.
 */
'use strict';

let state = { threads: [], sources: {} };

/** First and last line while lines are selected with the mouse. */
let selection = null;

function send(action, data) {
  location.href = SCHEME + TOKEN + ':' + encodeURIComponent(JSON.stringify({ action, ...data }));
}

function element(html) {
  const template = document.createElement('template');
  template.innerHTML = html;
  return template.content.firstElementChild;
}

const lines = () => [...document.querySelectorAll('tr.line')];

function findLine(side, line) {
  return document.querySelector(side === 'OLD' ? `tr.line[data-old="${line}"]` : `tr.line[data-new="${line}"]`);
}

function show(row) {
  const group = row.closest('tbody');
  if (group.hidden) {
    expand(group.previousElementSibling);
  }
}

function expand(placeholder) {
  placeholder.nextElementSibling.hidden = false;
  placeholder.remove();
}

/** Last row that belongs to a line, behind its comments. */
function lastRow(line) {
  let row = line;
  while (row.nextElementSibling && !row.nextElementSibling.matches('tr.line')) {
    row = row.nextElementSibling;
  }
  return row;
}

/* Editors */

function createEditor(editor) {
  const node = element('<div class="editor"><textarea></textarea><div class="problem"></div><div class="buttons"></div></div>');
  Object.assign(node, { data: { id: String(Math.random()).slice(2), ...editor } });
  const text = node.querySelector('textarea');
  text.value = editor.text;
  text.placeholder = 'Comment (Markdown)';
  text.addEventListener('input', () => updateButtons(node));
  updateButtons(node);
  return node;
}

function updateButtons(node) {
  const { kind, busy, error } = node.data;
  const text = node.querySelector('textarea');
  const buttons = node.querySelector('.buttons');
  const labels = kind === 'edit' ? [['save', 'Save']]
    : state.commentNow ? [['now', 'Comment Now'], ['draft', 'Add to Review']] : [['draft', 'Add to Review']];
  labels.push(['cancel', 'Cancel']);
  if (buttons.dataset.labels !== String(labels)) {
    buttons.dataset.labels = String(labels);
    buttons.replaceChildren(...labels.map(([act, label], index) => {
      const button = document.createElement('button');
      button.dataset.act = act;
      button.textContent = label;
      button.className = index === 0 ? 'primary' : '';
      return button;
    }));
  }
  buttons.querySelectorAll('button').forEach(button => {
    button.disabled = Boolean(busy) || (button.dataset.act !== 'cancel' && !text.value.trim())
      || (kind === 'new' && button.dataset.act !== 'cancel' && !state.canComment);
  });
  text.disabled = Boolean(busy);
  node.querySelector('.problem').textContent = busy ? '' : error || '';
}

function openEditor(editor, focus) {
  let node = findEditor(other => other.kind === editor.kind
    && (editor.kind === 'new' ? other.end === editor.end
      : editor.kind === 'reply' ? other.thread === editor.thread : other.comment === editor.comment));
  if (node) {
    // Selection may be different now, text is kept
    Object.assign(node.data, { start: editor.start });
  }
  else {
    node = createEditor(editor);
    if (editor.kind === 'new') {
      const row = element('<table><tr class="new"><td colspan="4"></td></tr></table>').querySelector('tr');
      row.firstElementChild.append(node);
      const line = lines()[editor.end];
      show(line);
      lastRow(line).after(row);
    }
    else if (editor.kind === 'reply') {
      threadNode(editor.thread)?.querySelector('.actions').before(node);
    }
    else {
      commentNode(editor.comment)?.append(node);
    }
  }
  markLines();
  if (focus) {
    node.querySelector('textarea').focus();
    node.scrollIntoView({ block: 'nearest' });
  }
}

const threadNode = id => [...document.querySelectorAll('.thread')].find(node => node.dataset.thread === id);
const commentNode = id => [...document.querySelectorAll('.comment')].find(node => node.dataset.comment === id);

function findEditor(filter) {
  return [...document.querySelectorAll('.editor')].find(node => filter(node.data));
}

function closeEditor(node) {
  (node.closest('tr.new') || node).remove();
  markLines();
}

function submit(node, act) {
  const text = node.querySelector('textarea').value.trim();
  const { id, kind, thread, comment, start, end } = node.data;
  Object.assign(node.data, { busy: true, error: '' });
  updateButtons(node);
  if (kind === 'edit') {
    send('edit', { editor: id, comment, text });
  }
  else if (kind === 'reply') {
    send('reply', { editor: id, thread, text, draft: act === 'draft' });
  }
  else {
    send('comment', { editor: id, text, draft: act === 'draft', ...anchor(start, end) });
  }
}

/** Unchanged lines at the start of a selection belong to the version of the last line. */
function anchor(start, end) {
  const [first, last] = [lines()[start], lines()[end]];
  const side = last.matches('.removed') ? 'OLD' : 'NEW';
  const startSide = first.matches('.removed') ? 'OLD' : first.matches('.added') ? 'NEW' : side;
  const number = (row, version) => Number(version === 'OLD' ? row.dataset.old : row.dataset.new);
  return { startSide, startLine: number(first, startSide), side, line: number(last, side) };
}

/* Called by Eclipse */

/** Texts that are not sent yet, they are kept while another file is shown. */
function saveEditors() {
  return [...document.querySelectorAll('.editor')]
    .map(node => ({ ...node.data, text: node.querySelector('textarea').value }))
    .filter(editor => editor.busy || editor.text.trim());
}

function finished(id, error) {
  const node = findEditor(editor => editor.id === id);
  if (node && error) {
    Object.assign(node.data, { busy: false, error });
    updateButtons(node);
  }
  else if (node) {
    closeEditor(node);
  }
}

function update(newState) {
  // Editors for new comments stay where they are, others are part of the threads
  const focused = document.activeElement?.closest?.('.editor')?.data.id;
  const editors = saveEditors().filter(editor => editor.kind !== 'new');
  state = newState;
  document.body.classList.toggle('commentable', state.canComment);
  document.getElementById('notice').textContent = state.notice;
  document.querySelectorAll('tr.comments').forEach(row => row.remove());
  document.getElementById('top').innerHTML = state.top;
  for (const thread of state.threads) {
    const line = findLine(thread.side, thread.line);
    const row = element('<table><tr class="comments"><td colspan="4"></td></tr></table>').querySelector('tr');
    row.firstElementChild.innerHTML = thread.html;
    show(line);
    let last = line;
    while (last.nextElementSibling?.matches('tr.comments')) {
      last = last.nextElementSibling;
    }
    last.after(row);
  }
  for (const editor of editors) {
    openEditor(editor, editor.id === focused);
  }
  document.querySelectorAll('tr.new .editor').forEach(updateButtons);
}

function restoreEditors(editors) {
  editors.forEach(editor => openEditor(editor, false));
}

/* Events */

function markLines() {
  const all = lines();
  all.forEach(row => row.classList.remove('selected'));
  const ranges = [...document.querySelectorAll('tr.new .editor')].map(node => node.data);
  if (selection) {
    ranges.push(selection);
  }
  for (const range of ranges) {
    all.slice(Math.min(range.start, range.end), Math.max(range.start, range.end) + 1)
      .forEach(row => row.classList.add('selected'));
  }
}

const index = row => lines().indexOf(row);

document.addEventListener('mousedown', event => {
  const button = event.target.closest('button.add');
  if (button) {
    event.preventDefault();
    const start = index(button.closest('tr'));
    selection = { start, end: start };
    document.body.classList.add('selecting');
    markLines();
  }
});

document.addEventListener('mouseover', event => {
  const row = selection && event.target.closest('tr.line');
  if (row && row.querySelector('button.add')) {
    selection.end = index(row);
    markLines();
  }
});

document.addEventListener('mouseup', () => {
  if (selection) {
    const { start, end } = selection;
    selection = null;
    document.body.classList.remove('selecting');
    openEditor({ kind: 'new', start: Math.min(start, end), end: Math.max(start, end), text: '' }, true);
  }
});

document.addEventListener('click', event => {
  const placeholder = event.target.closest('tr.expand');
  if (placeholder) {
    expand(placeholder.closest('tbody'));
    return;
  }
  const node = event.target.closest('[data-act]');
  // Texts of comments are written by others
  if (!node || node.closest('.text')) {
    return;
  }
  event.preventDefault();
  const act = node.dataset.act;
  const editor = node.closest('.editor');
  const comment = node.closest('.comment')?.dataset.comment;
  const thread = node.closest('.thread')?.dataset.thread;
  if (editor) {
    if (act === 'cancel') {
      closeEditor(editor);
    }
    else {
      submit(editor, act);
    }
  }
  else if (act === 'reply') {
    openEditor({ kind: 'reply', thread, text: '' }, true);
  }
  else if (act === 'edit') {
    openEditor({ kind: 'edit', comment, text: state.sources[comment] }, true);
  }
  else if (act === 'delete') {
    send('delete', { comment });
  }
  else if (act === 'resolve' || act === 'reopen') {
    send('resolve', { thread, resolved: act === 'resolve' });
  }
  else if (act === 'open') {
    send('open', { line: Number(node.closest('tr.line')?.dataset.new || 0) });
  }
});

document.addEventListener('keydown', event => {
  const editor = event.target.closest('.editor');
  if (editor && event.key === 'Enter' && (event.metaKey || event.ctrlKey)) {
    editor.querySelector('button.primary:not(:disabled)')?.click();
    event.preventDefault();
  }
});
