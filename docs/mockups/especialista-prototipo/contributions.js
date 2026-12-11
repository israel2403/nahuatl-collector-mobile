'use strict';

window.CorpusContributions = (() => {
  const prefix = 'cne-contribution:';
  const requiredTakes = 3;
  const demoSpeaker = 'COL-DEMO-001';

  function list() {
    try {
      return Object.keys(localStorage).filter(key => key.startsWith(prefix))
        .map(key => JSON.parse(localStorage.getItem(key))).filter(Boolean);
    } catch {
      return [];
    }
  }

  function keyFor(item) {
    return JSON.stringify([item.speakerId, item.variant, item.nahuatl]
      .map(value => value.normalize('NFC').trim().replace(/\s+/g, ' ').toLocaleLowerCase('es')));
  }

  function publish(item) {
    const takes = item.takes || [];
    if (takes.length !== requiredTakes || new Set(takes.map(take => take.fingerprint || take.audioId)).size !== requiredTakes ||
        takes.some(take => !Number.isFinite(take.duration) || take.duration <= 0)) {
      throw new Error('El registro debe contener tres tomas distintas.');
    }
    if (list().some(other => other.id !== item.id && keyFor(other) === keyFor(item))) {
      throw new Error('Ya existe un registro para esta palabra o frase y este colaborador.');
    }
    localStorage.setItem(prefix + item.id, JSON.stringify(item));
  }

  function audioTransaction(mode, operation) {
    return new Promise((resolve, reject) => {
      const request = indexedDB.open('cne-audio', 1);
      request.onupgradeneeded = () => request.result.createObjectStore('takes');
      request.onerror = () => reject(request.error);
      request.onsuccess = () => {
        const db = request.result;
        const transaction = db.transaction('takes', mode);
        const result = operation(transaction.objectStore('takes'));
        transaction.oncomplete = () => { db.close(); resolve(result.result); };
        transaction.onabort = () => { db.close(); reject(transaction.error); };
      };
    });
  }

  async function saveAudio(file, recordedDuration) {
    if (!file.size || !file.type.startsWith('audio/')) throw new Error('Selecciona un archivo de audio válido.');
    const url = URL.createObjectURL(file);
    const audio = new Audio();
    let timer;
    let duration;
    try {
      duration = await new Promise((resolve, reject) => {
        const invalid = () => reject(new Error('No se pudo leer la duración del audio.'));
        audio.onloadedmetadata = () => {
          const seconds = Number.isFinite(audio.duration) ? audio.duration : recordedDuration;
          if (Number.isFinite(seconds) && seconds > 0) resolve(seconds);
          else invalid();
        };
        audio.onerror = invalid;
        timer = setTimeout(invalid, 8000);
        audio.preload = 'metadata';
        audio.src = url;
      });
    } finally {
      clearTimeout(timer);
      audio.removeAttribute('src');
      URL.revokeObjectURL(url);
    }
    const bytes = new Uint8Array(await crypto.subtle.digest('SHA-256', await file.arrayBuffer()));
    const fingerprint = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('');
    await audioTransaction('readwrite', store => store.put(file, fingerprint));
    return { audioId: fingerprint, fingerprint, duration, name: file.name, status: 'Pendiente' };
  }

  async function play(button) {
    button.disabled = true;
    try {
      const file = await audioTransaction('readonly', store => store.get(button.dataset.audioFile));
      if (!file) throw new Error('El archivo no está disponible en este navegador.');
      if (!button.isConnected) return;
      const audio = document.createElement('audio');
      audio.controls = true;
      audio.setAttribute('aria-label', button.getAttribute('aria-label') || 'Escuchar toma');
      const url = URL.createObjectURL(file);
      const observer = new MutationObserver(() => {
        if (audio.isConnected) return;
        URL.revokeObjectURL(url);
        observer.disconnect();
      });
      audio.src = url;
      button.replaceWith(audio);
      observer.observe(document.body, { childList: true, subtree: true });
    } catch {
      button.textContent = 'Audio no disponible · Reintentar';
      button.disabled = false;
    }
  }

  document.addEventListener('click', event => {
    const button = event.target.closest('[data-audio-file]');
    if (button) play(button);
  });

  return { prefix, requiredTakes, demoSpeaker, list, keyFor, publish, saveAudio };
})();
