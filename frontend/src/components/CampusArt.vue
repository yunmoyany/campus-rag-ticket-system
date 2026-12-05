<template>
  <img
    class="campus-art"
    :src="campusImage"
    width="1536"
    height="1024"
    alt="纸雕校园：书页化作河流，连桥通往暖光图书馆，橙色圆环与青绿树林相映"
    decoding="async"
    fetchpriority="high"
  />
</template>

<script setup>
import campusImage from '../assets/campus-paper-world.png'
</script>
