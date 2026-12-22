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
  text.addEventListener('input', () => {
    updateButtons(node);
    searchPeople(text);
  });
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
      threadNode(editor.thread)?.querySelector('[data-act=reply]').parentElement.before(node);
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

/* Differences */

/** Index of the difference that was shown last. */
let current = -1;

/** Changed lines that follow each other. */
function differences() {
  const all = [];
  let previousChanged = false;
  for (const line of lines()) {
    const changed = !line.matches('.unchanged');
    if (changed && previousChanged) {
      all.at(-1).push(line);
    }
    else if (changed) {
      all.push([line]);
    }
    previousChanged = changed;
  }
  return all;
}

const topOf = rows => rows[0].getBoundingClientRect().top;
const bottomOf = rows => rows.at(-1).getBoundingClientRect().bottom;

/**
 * Shows the next (1) or previous (-1) difference.
 * @param fromEdge Start with the first or last difference instead of the current position.
 * @return false if there are no further differences.
 */
function showDifference(step, fromEdge) {
  const all = differences();
  let next;
  if (fromEdge) {
    next = step > 0 ? 0 : all.length - 1;
  }
  else if (all[current] && bottomOf(all[current]) > 0 && topOf(all[current]) < innerHeight) {
    next = current + step;
  }
  else if (step > 0) {
    next = all.findIndex(rows => topOf(rows) >= 0);
  }
  else {
    next = all.filter(rows => topOf(rows) < 0).length - 1;
  }
  if (!all[next]) {
    return false;
  }
  current = next;
  document.querySelectorAll('tr.current').forEach(row => row.classList.remove('current'));
  all[next].forEach(row => row.classList.add('current'));
  const height = bottomOf(all[next]) - topOf(all[next]);
  // Large differences start at the top
  scrollBy(0, topOf(all[next]) - Math.max(Math.min(60, innerHeight / 3), (innerHeight - height) / 2));
  return true;
}

/* People */

/** Mention that is typed at the moment: text field, position behind the @, query, found people and selected one. */
let mention = null;

function searchPeople(text) {
  const before = text.value.slice(0, text.selectionStart);
  const match = /(?:^|[^\p{L}\p{N}_@.\/-])@([\p{L}\p{N}_.-]*)$/u.exec(before);
  if (!match) {
    closePeople();
    return;
  }
  const [, query] = match;
  mention = { people: [], ...mention, text, start: before.length - query.length, query };
  send('people', { query });
}

/** Called by Eclipse, once for the pull request and once for all users. */
function showPeople(query, people, message) {
  if (mention?.query !== query) {
    return;
  }
  const selected = mention.people[mention.selected]?.login;
  document.getElementById('people')?.remove();
  mention.people = people;
  mention.selected = Math.max(0, people.findIndex(person => person.login === selected));
  if (!people.length && !message) {
    return;
  }
  const list = element('<div id="people"></div>');
  for (const person of people) {
    const entry = element('<div class="person"><b></b> <span class="muted"></span></div>');
    entry.querySelector('b').textContent = person.login;
    entry.querySelector('span').textContent = person.name;
    list.append(entry);
  }
  if (message) {
    const entry = element('<div class="muted"></div>');
    entry.textContent = message;
    list.append(entry);
  }
  const { left, top } = position(mention.text, mention.start - 1);
  Object.assign(list.style, { left: `${left}px`, top: `${top}px` });
  document.body.append(list);
  selectPerson(mention.selected);
  list.scrollIntoView({ block: 'nearest' });
}

/** Position below a character of a text field, calculated with a copy because the browser doesn't provide it. */
function position(text, index) {
  const style = getComputedStyle(text);
  const copy = document.createElement('div');
  for (const name of ['boxSizing', 'width', 'padding', 'border', 'font']) {
    copy.style[name] = style[name];
  }
  Object.assign(copy.style,
    { position: 'absolute', top: 0, left: 0, visibility: 'hidden', whiteSpace: 'pre-wrap', overflowWrap: 'break-word' });
  const marker = document.createElement('span');
  marker.textContent = '@';
  copy.append(text.value.slice(0, index), marker);
  document.body.append(copy);
  const field = text.getBoundingClientRect();
  const result = { left: field.left + scrollX + marker.offsetLeft,
    top: field.top + scrollY + marker.offsetTop + marker.offsetHeight - text.scrollTop };
  copy.remove();
  return result;
}

function selectPerson(index) {
  const count = mention.people.length;
  mention.selected = count ? (index + count) % count : 0;
  document.querySelectorAll('.person').forEach((node, i) => node.classList.toggle('selected', i === mention.selected));
}

function insertPerson(index) {
  const { text, start, query, people } = mention;
  closePeople();
  text.focus();
  text.setSelectionRange(start, start + query.length);
  // Can be undone, contrary to a new value
  document.execCommand('insertText', false, people[index].login + ' ');
}

function closePeople() {
  mention = null;
  document.getElementById('people')?.remove();
}

/** @return true if the key was used for the list. */
function handlePeopleKey(event) {
  if (!document.getElementById('people') || event.isComposing) {
    return false;
  }
  if (event.key === 'Escape') {
    closePeople();
    return true;
  }
  if (!mention.people.length || event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) {
    return false;
  }
  switch (event.key) {
    case 'ArrowDown':
      selectPerson(mention.selected + 1);
      return true;
    case 'ArrowUp':
      selectPerson(mention.selected - 1);
      return true;
    case 'Enter':
    case 'Tab':
      insertPerson(mention.selected);
      return true;
    case 'ArrowLeft':
    case 'ArrowRight':
    case 'Home':
    case 'End':
      closePeople();
      return false;
    default:
      return false;
  }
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

function showThread(id) {
  const thread = threadNode(id);
  thread?.querySelector('details')?.setAttribute('open', '');
  document.querySelectorAll('.thread.shown').forEach(node => node.classList.remove('shown'));
  thread?.classList.add('shown');
  thread?.scrollIntoView({ block: 'center' });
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
  if (event.target.closest('#people')) {
    // Text field keeps the focus
    event.preventDefault();
    const entry = event.target.closest('.person');
    if (entry) {
      insertPerson([...document.querySelectorAll('.person')].indexOf(entry));
    }
    return;
  }
  closePeople();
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

document.addEventListener('focusout', closePeople);

document.addEventListener('keydown', event => {
  if (handlePeopleKey(event)) {
    event.preventDefault();
    return;
  }
  const editor = event.target.closest('.editor');
  if (editor && event.key === 'Enter' && (event.metaKey || event.ctrlKey)) {
    editor.querySelector('button.primary:not(:disabled)')?.click();
    event.preventDefault();
  }
});
