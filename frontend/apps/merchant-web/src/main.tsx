import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import '@life/shared-theme'
import './styles/main.css'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
