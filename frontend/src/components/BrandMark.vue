<template>
  <img class="brand-image" :src="imageUrl" alt="" aria-hidden="true" width="64" height="64" />
</template>

<script setup>
const imageUrl = `${import.meta.env.BASE_URL}zhixiaoyuan-brand.png`
</script>
