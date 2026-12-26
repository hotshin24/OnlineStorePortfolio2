import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import { PreviewNote } from './PreviewNote'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PreviewNote />
    <App />
  </StrictMode>,
)
