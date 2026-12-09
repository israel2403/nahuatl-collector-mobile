
const paths = {
  home:'M3 10 12 3l9 7v10h-6v-6H9v6H3z', records:'M4 10v4m4-7v10m4-14v18m4-14v10m4-7v4',
  sync:'M4 11a8 8 0 0 1 14-5l2 2m0-5v5h-5m5 5a8 8 0 0 1-14 5l-2-2m0 5v-5h5',
  user:'M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2z M16 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0',
  queue:'M9 4H5v17h14V4h-4M9 3h6v4H9z M8 12h8m-8 4h5', validated:'M22 12l-2 3-1 4-4 1-3 2-3-2-4-1-1-4-2-3 2-3 1-4 4-1 3-2 3 2 4 1 1 4z M8 12l3 3 5-6',
  back:'m15 5-7 7 7 7', play:'m8 5 11 7-11 7z', pause:'M9 5v14m6-14v14', stop:'M6 6h12v12H6z',
  mic:'M9 11V5a3 3 0 0 1 6 0v6a3 3 0 0 1-6 0z M5 10v1a7 7 0 0 0 14 0v-1m-7 8v4m-3 0h6',
  plus:'M12 5v14M5 12h14', check:'m5 12 4 4L19 6', close:'m6 6 12 12M18 6 6 18',
  trash:'M3 6h18M9 6V3h6v3m4 0-1 15H6L5 6m5 4v7m4-7v7',
  eye:'M2 12s4-6 10-6 10 6 10 6-4 6-10 6-10-6-10-6z M15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0'
};
const icon = name => '<svg class="icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="' + paths[name] + '"/></svg>';
