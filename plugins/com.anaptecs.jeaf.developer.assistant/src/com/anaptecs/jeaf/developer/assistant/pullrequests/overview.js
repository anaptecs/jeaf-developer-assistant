/* Divider between the two columns */
'use strict';

const MIN_WIDTH = 120;

const divider = document.getElementById('divider');
const columns = divider.parentElement;

let width = 0;

divider.addEventListener('mousedown', event => {
  event.preventDefault();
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
  if (document.body.classList.contains('resizing')) {
    document.body.classList.remove('resizing');
    // Kept by Eclipse for the page after a refresh
    if (width) {
      location.href = SCHEME + TOKEN + ':' + encodeURIComponent(JSON.stringify({ width }));
    }
  }
});
