<script setup lang="ts">
import Button from 'primevue/button'
import Toast from 'primevue/toast'
import { useAuth } from './auth'

const auth = useAuth()
</script>

<template>
  <Toast />
  <header v-if="auth.user" class="topbar">
    <strong>Invoice Intake</strong>
    <nav>
      <RouterLink to="/">Invoices</RouterLink>
      <RouterLink v-if="auth.canUpload" to="/upload">Upload</RouterLink>
    </nav>
    <span class="muted">{{ auth.name }}</span>
    <Button label="Log out" size="small" severity="secondary" text @click="auth.logOut()" />
  </header>
  <main><RouterView /></main>
</template>
