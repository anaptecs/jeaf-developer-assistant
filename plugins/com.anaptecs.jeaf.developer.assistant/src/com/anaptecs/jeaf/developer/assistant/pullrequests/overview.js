/* Divider between the columns and links to the comments on tab Changes */
'use strict';

const MIN_WIDTH = 9 * parseFloat(getComputedStyle(document.documentElement).fontSize);

const divider = document.getElementById('divider');
const columns = divider.parentElement;

// Keys scroll the left column until the other one is clicked
addEventListener('focus', () => {
  if (document.activeElement === document.body) {
    document.querySelector('.main').focus({ preventScroll: true });
  }
});

/** New width or 0 if the divider was not moved. */
let width = 0;

function send(message) {
  location.href = SCHEME + TOKEN + ':' + encodeURIComponent(JSON.stringify(message));
}

divider.addEventListener('mousedown', event => {
  event.preventDefault();
  width = 0;
  document.body.classList.add('resizing');
});

document.addEventListener('mousemove', event => {
  if (document.body.classList.contains('resizing')) {
    const area = columns.getBoundingClientRect();
    width = Math.round(Math.max(MIN_WIDTH, Math.min(area.right - event.clientX, area.width - MIN_WIDTH)));
    columns.style.setProperty('--status-width', `${width}px`);
  }
});

document.addEventListener('mouseup', () => {
  document.body.classList.remove('resizing');
  if (width) {
    send({ action: 'resize', width });
    width = 0;
  }
});

divider.addEventListener('dblclick', () => {
  columns.style.removeProperty('--status-width');
  send({ action: 'resize', width: 0 });
});

/** Missing if there are no builds that are only loaded on demand. */
const earlierBuilds = document.getElementById('earlier-builds');

let buildsRequested = false;

earlierBuilds?.addEventListener('toggle', () => {
  if (earlierBuilds.open && !buildsRequested) {
    buildsRequested = true;
    send({ action: 'builds' });
  }
});

/** Without title, the builds could not be loaded. They are requested again when they are expanded the next time. */
function showEarlierBuilds(title, content) {
  if (title) {
    earlierBuilds.querySelector('summary').textContent = title;
  }
  earlierBuilds.lastElementChild.outerHTML = content;
  buildsRequested = Boolean(title);
}

document.addEventListener('click', event => {
  const link = event.target.closest('[data-thread]');
  // Texts of comments are written by others
  if (link && !link.closest('.text')) {
    event.preventDefault();
    send({ action: 'show', thread: link.dataset.thread });
  }
});
