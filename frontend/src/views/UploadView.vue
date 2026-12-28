<script setup lang="ts">
import FileUpload, { type FileUploadUploaderEvent } from 'primevue/fileupload'
import Message from 'primevue/message'
import ProgressBar from 'primevue/progressbar'
import { useToast } from 'primevue/usetoast'
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { api, explain } from '../api'
import { useAuth } from '../auth'
import { size } from '../format'

interface Upload { name: string; size: number; state: 'uploading' | 'stored' | 'known' | 'failed'; id?: string; error?: string }

const auth = useAuth()
const router = useRouter()
const toast = useToast()
const uploads = ref<Upload[]>([])

async function send(event: FileUploadUploaderEvent) {
  const files = [event.files].flat()
  const batch = files.map((file) => ({ file, upload: reactive<Upload>({ name: file.name, size: file.size, state: 'uploading' }) }))
  uploads.value.unshift(...batch.map((b) => b.upload))
  // One after another: twenty scans at once would only slow each other down.
  for (const { file, upload } of batch) await sendOne(file, upload)

  const only = batch.length === 1 ? batch[0]!.upload : undefined
  if (only?.id) {
    if (only.state === 'known') {
      toast.add({ severity: 'info', summary: 'Already uploaded', detail: 'This is the existing invoice.', life: 5000 })
    }
    await router.push({ name: 'invoice', params: { id: only.id } })
  }
}

async function sendOne(file: File, upload: Upload) {
  try {
    const response = await api.uploadInvoiceRaw({ file })
    upload.id = (await response.value()).id
    upload.state = response.raw.status === 200 ? 'known' : 'stored'
  } catch (error) {
    upload.error = await explain(error)
    upload.state = 'failed'
  }
}
</script>

<template>
  <h1>Upload invoices</h1>
  <Message v-if="!auth.canUpload" severity="warn" :closable="false">Your role can read invoices but not upload them.</Message>
  <FileUpload
    v-else
    custom-upload
    auto
    multiple
    accept=".xml,.pdf,.png,.jpg,.jpeg,.tif,.tiff"
    :max-file-size="20 * 1024 * 1024"
    choose-label="Choose files"
    :show-upload-button="false"
    :show-cancel-button="false"
    @uploader="send"
  >
    <template #content="{ messages }">
      <Message v-for="message in messages" :key="message" severity="error">{{ message }}</Message>
      <p v-if="!uploads.length" class="muted">
        Drop files here: Peppol UBL (XML), PDF, PNG, JPEG or TIFF, up to 20 MB each.
      </p>
      <ul v-else class="uploads">
        <li v-for="(upload, i) in uploads" :key="uploads.length - i">
          <div class="row">
            <span>{{ upload.name }}</span>
            <span class="muted">{{ size(upload.size) }}</span>
            <RouterLink v-if="upload.id" :to="{ name: 'invoice', params: { id: upload.id } }">
              {{ upload.state === 'known' ? 'Already uploaded, open' : 'Open' }}
            </RouterLink>
          </div>
          <ProgressBar v-if="upload.state === 'uploading'" mode="indeterminate" style="height: 4px" />
          <Message v-if="upload.error" severity="error" size="small" :closable="false">{{ upload.error }}</Message>
        </li>
      </ul>
    </template>
  </FileUpload>
</template>
