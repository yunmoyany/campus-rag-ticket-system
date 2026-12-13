<template>
  <svg class="app-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path v-for="(path, i) in (paths[name] || paths.spark)" :key="i" :d="path" /></svg>
</template>
<script setup>
defineProps({ name: { type: String, default: 'spark' } })
const paths = {
  chart: ['M4 20h16M6 17v-5h3v5M11 17V7h3v10M16 17V4h3v13'],
  spark: ['m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5L12 3Z', 'm20 2 .6 1.4L22 4l-1.4.6L20 6l-.6-1.4L18 4l1.4-.6L20 2Z'],
  chat: ['M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z', 'M8 9h8', 'M8 13h5'],
  ticket: ['M3 7a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v3a2 2 0 0 0 0 4v3a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-3a2 2 0 0 0 0-4V7Z', 'M14.5 5.5v2', 'M14.5 11v2', 'M14.5 16.5v2', 'M7.5 10.5h4', 'M7.5 13.5h2.5'],
  book: ['M12 5v16M12 5C8 2 4 3 2 4v15c3-1 6-1 10 2 4-3 7-3 10-2V4c-2-1-6-2-10 1Z'],
  card: ['M3 5h18v14H3z', 'M3 9h18M7 15h4'],
  home: ['m3 10 9-7 9 7v11H3V10Z', 'M9 21v-8h6v8'],
  cap: ['m2 9 10-5 10 5-10 5L2 9Z', 'M6 11v6c4 3 8 3 12 0v-6M22 9v7'],
  arrow: ['M5 12h14m-5-5 5 5-5 5'], arrowUp: ['M12 19V5m-6 6 6-6 6 6'], plus: ['M12 5v14M5 12h14'],
  shield: ['m12 3 8 3v6c0 5-8 9-8 9s-8-4-8-9V6l8-3Z', 'm8 12 3 3 5-6'],
  help: ['M9 8a3 3 0 1 1 5 2c-2 1-2 2-2 3', 'M12 17h.01', 'M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z'],
  logout: ['M9 4H4v16h5M10 12h11m-4-4 4 4-4 4'], search: ['M11 19a8 8 0 1 0 0-16 8 8 0 0 0 0 16Z', 'm21 21-4.35-4.35'],
  clock: ['M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0Z', 'M12 7v5l3 2'], check: ['m5 12 4 4L19 6'],
  file: ['M14 2H4v20h16V8l-6-6Z', 'M14 2v6h6M8 12h8M8 16h6'], copy: ['M8 8h13v13H8z', 'M16 4V2H2v14h2'], refresh: ['M20 7a9 9 0 1 0 1 8', 'M20 2v5h-5']
}
</script>

