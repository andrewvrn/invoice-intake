<script setup lang="ts">
import Button from 'primevue/button'
import Message from 'primevue/message'
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuth } from '../auth'

const auth = useAuth()
const route = useRoute()
const router = useRouter()
const failed = ref(false)

onMounted(async () => {
  if (route.query.error === 'unreachable') {
    failed.value = true
    return
  }
  try {
    await router.replace(await auth.finishLogIn())
  } catch {
    failed.value = true // cancelled, expired, or the page was opened by hand
  }
})
</script>

<template>
  <div v-if="failed" class="panel">
    <Message severity="error" :closable="false">The login did not work. The login service may still be starting.</Message>
    <p><Button label="Try again" @click="auth.logIn('/')" /></p>
  </div>
  <p v-else class="muted">Logging in…</p>
</template>
