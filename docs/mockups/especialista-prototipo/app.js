'use strict';

const screen = document.querySelector('#screen');
const header = document.querySelector('#header');
const nav = document.querySelector('#nav');
const dialog = document.querySelector('#dialog');
const notice = document.querySelector('#toast');
const profiles = { general: 'Colaborador', specialized: 'Especialista' };
const requested = new URLSearchParams(location.search).get('perfil') || document.body.dataset.profile;
const profile = requested === 'especialista' ? 'specialized' : requested === 'colaborador' ? 'general' : '';
const contributorProfile = {
  variant:'Sierra de Zongolica',region:'Zongolica, Veracruz',
  dailyGoal:{Palabra:5,Frase:3}
};
const specialistDailyGoal = {Palabra:5,Frase:3};
const demoAccounts = {
  'colaborador@demo.mx': {role:'general', id:'COL-DEMO-001'},
  'colaborador2@demo.mx': {role:'general', id:'COL-DEMO-002'},
  'especialista@demo.mx': {role:'specialized'}
};
const key = 'corpus-demo-v1-' + (profile || 'selector');
const seed = [
  ['REG-010','Kuali tonali, noikni','Buenos días, mi amigo','Frase','Saludos','Pendiente de validación','Sincronizado',12],
  ['REG-011','Xochitl','Flor','Palabra','Naturaleza','Pendiente de validación','Sincronizado',8],
  ['REG-012','Nimitztlazohtla','Te quiero','Frase','Familia','Pendiente de validación','Sincronizado',11],
  ['REG-013','Atl','Agua','Palabra','Agua y elementos','Pendiente de validación','Sincronizado',9],
  ['REG-015','Tletl','Fuego','Palabra','Naturaleza','Pendiente','Sin sincronizar',14],
  ['REG-016','Tepētl','Montaña','Palabra','Naturaleza','Pendiente','Sin sincronizar',10],
  ['REG-017','Tlazohkamati','Gracias','Palabra','Saludos','Pendiente','Sincronizado',7],
  ['NAH-0412','Xōchitl','Flor silvestre','Palabra','Botánica','Aprobado','Sincronizado',12],
  ['NAH-0409','Ātl tlapalli','Agua de río cristalina','Frase','Vida cotidiana','Corrección solicitada','Sincronizado',16],
  ['NAH-0408','Noyōllōtl','Mi corazón','Palabra','Familia','Incorrecto','Sincronizado',10],
  ['NAH-0407','Cualli tonalli, ¿quen tinemi?','Buenos días, ¿cómo estás?','Frase','Saludos','Aprobado','Sincronizado',18]
].map(([id,nahuatl,spanish,type,category,status,sync,duration]) => ({
  id,nahuatl,spanish,type,category,status,sync,duration,variant:id.startsWith('NAH') ? 'Sierra Norte' : 'Zongolica, Veracruz',
  translation:id === 'REG-010' ? 'Parcial' : 'Completa', known:id === 'REG-010' ? 'Kuali = Bueno' : '',
  notes:id === 'REG-010' ? 'Saludo matutino cordial utilizado entre personas cercanas.' : '',
  tags:id === 'REG-010' ? ['Saludos','Uso cotidiano'] : [], history:[], owner:['REG-013','REG-015','REG-016','REG-017'].includes(id)
}));
const fresh = () => ({role:'',records:structuredClone(seed),draft:{},syncJob:null});
let state;
try { state = JSON.parse(sessionStorage.getItem(key)) || fresh(); } catch { state = fresh(); }
let route = state.role ? 'home' : 'login';
let tab = 'home';
let stack = [];
let id = '';
let filter = 'Todos';
let query = '';
let syncTimer;
let playbackTimer;
let playbackId = '';
let toastTimer;
let tagSelection = [];
let decision;
let loginEmail = '';

const contributions = window.CorpusContributions;
const maxTakes = contributions.requiredTakes;
let uploading = false;
let recording;
const inCapture = () => route === 'ready' || route === 'captureReview';
const canSync = item => takesOf(item).length === maxTakes && takesOf(item).every(take => take.audioId);
function refreshContributions() {
  for (const item of contributions.list()) {
    const index = state.records.findIndex(record => record.id === item.id);
    if (index >= 0 && state.records[index].sync !== 'Sincronizado') continue;
    const record = {...item, owner: !specialist(), sync: 'Sincronizado', reviewTakes: item.takes};
    if (index < 0) state.records.unshift(record);
    else state.records[index] = record;
  }
}
const takesOf = item => item.takes ?? (item.duration ? [{duration:item.duration}] : []);
const pendingReview = 'Pendiente de validación';
const correctionRequested = 'Corrección solicitada';
const reviewStatuses = [pendingReview,'Completo','Parcial','Incorrecto'];
const outcomes = [...reviewStatuses.slice(1), correctionRequested];
const reviewedTakes = item => item.reviewTakes ?? [];
const correctCount = item => reviewedTakes(item).filter(take => take.status === 'Correcto').length;
const needsReview = item => reviewedTakes(item).some(take => take.status === 'Pendiente');
const hasCorrection = item => reviewedTakes(item).some(take => take.correction);
function reviewStatus(item) {
  const correct = correctCount(item);
  if (hasCorrection(item)) return correctionRequested;
  if (correct === maxTakes) return 'Completo';
  if (needsReview(item)) return pendingReview;
  return correct ? 'Parcial' : 'Incorrecto';
}
function prepareSpecialistRecords() {
  const legacy = {
    [pendingReview]:['Pendiente','Pendiente','Pendiente'],
    Aprobado:['Correcto','Correcto','Correcto'],
    Rechazado:['Incorrecto','Incorrecto','Incorrecto'],
    Incorrecto:['Incorrecto','Incorrecto','Incorrecto'],
    [correctionRequested]:['Correcto','Correcto','Incorrecto']
  };
  for (const item of state.records) {
    if (reviewedTakes(item).length || !Object.hasOwn(legacy,item.status)) continue;
    const previous = item.history.at(-1);
    item.reviewTakes = legacy[item.status].map((status,index) => ({
      duration:takesOf(item)[index]?.duration ?? Math.max(1,item.duration + index * 3 - 3),
      status,
      ...(status === 'Incorrecto' && item.status === correctionRequested
        ? {correction:{reason:previous?.reason || 'Revisar la pronunciación.',checks:previous?.checks || []}} : {})
    }));
    item.history = item.history.map(event => ({...event,status:
      ['Aprobado','Rechazado'].includes(event.status) ? (event.status === 'Aprobado' ? 'Correcto' : 'Incorrecto') : event.status
    }));
  }
}
const specialistRecords = () => state.records.filter(item => reviewedTakes(item).length);
const current = () => (specialist() ? specialistRecords() : owned()).find(item => item.id === id);
const speakerId = () => state.speakerId || contributions.demoSpeaker;
const owned = () => state.records.filter(item => item.owner && (item.speakerId || contributions.demoSpeaker) === speakerId());
const specialist = () => state.role === 'specialized';
function save() {
  try { sessionStorage.setItem(key, JSON.stringify(state)); } catch { /* Local file storage can be unavailable. */ }
}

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
const esc = value => String(value ?? '').replace(/[&<>"']/g, char => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[char]));
const button = (label, action, style = '', glyph = '', extra = '') => `<button type="button" class="btn ${style}" data-action="${action}" ${extra}>${glyph ? icon(glyph) : ''}${esc(label)}</button>`;
const round = (label, action, glyph, style = '') => `<button type="button" class="round ${style}" data-action="${action}" aria-label="${esc(label)}">${icon(glyph)}</button>`;
const title = (label, intro = '') => `<div class="stack"><h1 tabindex="-1">${esc(label)}</h1>${intro ? `<p class="muted">${esc(intro)}</p>` : ''}</div>`;
const tone = label => /^(Correcto|Completo|Sincronizado|Meta cumplida)$|Guardado/.test(label) ? 'good' : /Incorrecto|Error/.test(label) ? 'bad' : /Pendiente|Corrección|Sin sincronizar|Sincronizando|^Parcial$/.test(label) ? 'wait' : '';
const pill = label => `<span class="pill ${tone(label)}">${esc(label)}</span>`;
const fmt = value => '00:' + String(value).padStart(2,'0');
const wave = (moving = false) => `<div class="wave ${moving ? 'moving' : ''}" aria-hidden="true">${Array.from({length:23},(_,i) => `<i style="--height:${9 + (i * 23 % 41)}px;--delay:-${i * 39}ms"></i>`).join('')}</div>`;
const field = (label, name, value = '', options = '') => `<label>${label}<input name="${name}" value="${esc(value)}" ${options}></label>`;
const area = (label, name, value = '', options = '') => `<label>${label}<textarea name="${name}" ${options}>${esc(value)}</textarea></label>`;
const select = (label, name, options, value) => `<label>${label}<select name="${name}">${options.map(item => `<option ${item === value ? 'selected' : ''}>${esc(item)}</option>`).join('')}</select></label>`;
const submit = label => `<button class="btn primary" type="submit">${label}</button>`;

function navigate(next, recordId = id) {
  stack.push({route, id, filter, query});
  route = next;
  id = recordId;
  redraw(true);
}
function goBack() {
  const previous = stack.pop();
  if (!previous) return root(tab);
  ({route, id, filter, query} = previous);
  redraw(true);
}
function root(next, selected = 'Todos') {
  route = tab = next;
  stack = [];
  id = '';
  filter = selected;
  query = '';
  redraw(true);
}
function redraw(move = false) {
  if (!inCapture()) cancelRecording();
  if (move) {
    stopPlayback();
  }
  header.hidden = !state.role;
  header.innerHTML = `${stack.length ? round('Volver','back','back') : ''}<img src="emblema.png" alt=""><strong>Corpus Náhuatl–Español</strong>${round('Perfil','tab:profile','user','primary')}`;
  const tabs = specialist() ? [['home','Inicio','home'],['queue','Pendientes','queue'],['validated','Validados','validated'],['profile','Perfil','user']]
    : [['home','Inicio','home'],['records','Registros','records'],['sync','Sincronizar','sync'],['profile','Perfil','user']];
  nav.hidden = !state.role || stack.length > 0;
  nav.innerHTML = tabs.map(([target,label,glyph]) => `<button data-action="tab:${target}" ${tab === target ? 'aria-current="page"' : ''}>${icon(glyph)}${label}</button>`).join('');
  screen.className = 'stack' + (route === 'login' ? ' login' : '');
  screen.innerHTML = views[route]();
  if (move) {
    screen.classList.add('enter');
    window.scrollTo(0,0);
    screen.querySelector('h1')?.focus({preventScroll:true});
  }
}
function toast(message) {
  clearTimeout(toastTimer);
  notice.hidden = false;
  notice.innerHTML = `${icon('check')}<span class="grow">${esc(message)}</span><button data-action="dismiss" aria-label="Cerrar notificación">${icon('close')}</button>`;
  toastTimer = setTimeout(() => { notice.hidden = true; }, 4800);
}
function modal(heading, body, confirmAction = '', confirmLabel = 'Confirmar', style = 'primary') {
  dialog.innerHTML = `<div class="stack"><h2 id="dialog-title">${esc(heading)}</h2><p>${esc(body)}</p><div class="grid">${button(confirmAction ? 'Cancelar' : 'Cerrar','close-dialog','', '', 'autofocus')}${confirmAction ? button(confirmLabel,confirmAction,style) : ''}</div></div>`;
  dialog.showModal();
}
function login() {
  const choices = Object.entries(demoAccounts).filter(([,account]) => !profile || account.role === profile);
  return `<div class="stack center"><img class="brand" src="emblema.png" alt="">${title('Iniciar sesión','Corpus Lingüístico Náhuatl–Español')}</div>
  <form class="form section" data-form="login" novalidate>
    ${field('Correo electrónico','email',loginEmail,'type="email" autocomplete="username" placeholder="nombre@ejemplo.com" required')}
    <div class="row"><div class="grow">${field('Contraseña','password','','type="password" autocomplete="current-password" placeholder="••••••••" required')}</div>${round('Mostrar contraseña','password','eye')}</div>
    <p class="error" id="login-error" hidden></p>${submit('Iniciar sesión')}
  </form>
  ${button('¿Olvidaste tu contraseña?','forgot','text')}
  <div class="card stack role-links"><h2>${profile ? profiles[profile] : 'Acceso de demostración'}</h2>${choices.map(([address,account]) => button('Usar ' + profiles[account.role].toLowerCase() + (account.id ? ' ' + Number(account.id.slice(-3)) : ''),'fill:' + address,'secondary')).join('')}</div>
  ${button('Crear cuenta','signup','text')}
  ${profile ? '<a href="./' + (profile === 'general' ? 'especialista' : 'colaborador') + '.html">Cambiar de perfil</a>' : '<div class="role-entry"><a href="./colaborador.html">Abrir demo de colaborador</a><a href="./especialista.html">Abrir demo de especialista</a></div>'}`;
}

function hero(label, name, intro) {
  return `<div class="hero"><img src="emblema.png" alt=""><div class="stack grow"><p class="overline">${label}</p><h1 tabindex="-1">${name}</h1><small>${intro}</small></div></div>`;
}
function stat(count, label, style = '', action = '') {
  const body = `<strong>${count}</strong><small>${label}</small>`;
  return action ? `<button class="card stat ${style}" data-action="${action}">${body}</button>` : `<div class="tint stat ${style}">${body}</div>`;
}
function card(item, review = specialist()) {
  return `<article class="card record">${takesOf(item)[0]?.audioId ? '' : round('Reproducir ' + item.nahuatl,'play:' + item.id,'play')}
    <button class="open grow" data-action="open:${item.id}"><strong>${esc(item.nahuatl)}</strong>
    <small>${esc(item.spanish || 'Sin traducción')} · ${item.id}${item.speakerId ? ' · ' + esc(item.speakerId) : ''}</small>
    <small>${review ? correctCount(item) + ' de ' + maxTakes + ' tomas correctas' : takesOf(item).length + ' de ' + maxTakes + ' tomas'}</small></button>${pill(review ? reviewStatus(item) : item.sync)}</article>`;
}
function dailyGoal(items, targets, completedAt, description = '') {
  const start = new Date();
  start.setHours(0,0,0,0);
  const end = new Date(start);
  end.setDate(end.getDate() + 1);
  const today = items.filter(item => {
    const timestamp = completedAt(item);
    return timestamp >= start.getTime() && timestamp < end.getTime();
  });
  const goals = Object.entries(targets).map(([type,target]) => ({
    type,target,count:today.filter(item => item.type === type).length
  }));
  return `<section class="card stack" aria-labelledby="daily-goal-title">
    <div class="row between"><h2 id="daily-goal-title">Meta diaria</h2>
      ${goals.every(({count,target}) => count >= target) ? pill('Meta cumplida') : ''}</div>
    ${description ? `<p class="muted">${esc(description)}</p>` : ''}
    ${goals.map(({type,target,count}) => `<div class="stack">
      <label for="daily-${type}" class="row between"><span>${type === 'Palabra' ? 'Palabras' : 'Frases'}</span>
        <span>${count} de ${target}</span></label>
      <progress id="daily-${type}" max="${target}" value="${Math.min(count,target)}"></progress>
    </div>`).join('')}
  </section>`;
}
function reviewCompletedAt(item) {
  const completed = item.history.findLast(event => event.completedReview);
  if (completed) return completed.at;
  if (needsReview(item)) return undefined;
  return item.history.findLast(event => ['Correcto','Incorrecto'].includes(event.status))?.at;
}

function home() {
  if (specialist()) {
    const records = specialistRecords();
    const count = status => records.filter(item => reviewStatus(item) === status).length;
    return `${hero('Validación lingüística','Panel de Especialista','Revisión y validación lingüística')}
    ${dailyGoal(records, specialistDailyGoal, reviewCompletedAt, 'Cuenta cada palabra o frase cuando dictaminas sus tres tomas, sean correctas o incorrectas.')}
    <div class="grid">${stat(records.filter(needsReview).length,'Pendientes de revisión','peach','tab:queue')}
    ${stat(count('Completo'),'Completos','mint','outcome:Completo')}${stat(count('Parcial'),'Parciales','','outcome:Parcial')}
    ${stat(count('Incorrecto'),'Incorrectos','red','outcome:Incorrecto')}</div>
    ${button('Revisar registros pendientes','tab:queue','primary','queue')}
    <h2 class="section">Accesos rápidos</h2>${button('Registros completos','outcome:Completo','','validated')}${button('Registros incorrectos','outcome:Incorrecto')}
    ${button('Correcciones solicitadas','outcome:' + correctionRequested)}${button('Buscar registros','search-queue','','records')}
    <h2 class="section">Actividad reciente de validación</h2>${records.filter(item => outcomes.includes(reviewStatus(item)) || item.history.length).sort((a,b) => (b.history.at(-1)?.at || 0) - (a.history.at(-1)?.at || 0)).slice(0,2).map(item => card(item)).join('')}`;
  }
  const items = owned();
  const synced = items.filter(item => item.sync === 'Sincronizado').length;
  return `${hero('Corpus Náhuatl–Español','Bienvenido, Colaborador',contributorProfile.variant)}
  ${dailyGoal(items, contributorProfile.dailyGoal, item => item.created)}
  ${button('Registrar audio','new','primary','mic')}${button('Mis registros','tab:records','secondary','records')}
  <div class="card stack"><h2>Estado de sincronización</h2><p class="muted">${Math.round(synced / (items.length || 1) * 100)}% sincronizado en este navegador</p>
  <div class="grid three">${stat(items.length,'Guardados localmente')}${stat(items.length - synced,'Pendientes','peach')}${stat(synced,'Sincronizados','mint')}</div></div>
  <h2 class="section">Acciones rápidas</h2><div class="grid three">${button('Nueva grabación','new','','plus')}${button('Registros locales','tab:records')}${button('Sincronizar pendientes','tab:sync')}</div>
  <div class="row between section"><h2>Actividad reciente</h2>${button('Ver todo','tab:records','text')}</div>
  ${[...items].sort((a,b) => (b.created || 0) - (a.created || 0) || (a.id === 'REG-015' ? -1 : b.id === 'REG-015' ? 1 : 0)).slice(0,2).map(item => card(item,false)).join('')}`;
}
const group = () => route === 'records' ? owned() : route === 'queue' ? specialistRecords().filter(needsReview) :
  specialistRecords().filter(item => outcomes.includes(reviewStatus(item)) || hasCorrection(item));
const normalize = value => value.normalize('NFD').replace(/\p{Diacritic}/gu,'').toLowerCase();
function results() {
  const search = normalize(query.trim());
  const items = group().filter(item => {
    const matching = normalize([item.nahuatl,item.spanish,item.id,item.speakerId,item.variant,item.region,item.category].join(' ')).includes(search);
    return matching && (filter === 'Todos' || filter === item.type || filter === (specialist() ? reviewStatus(item) : item.status) || filter === item.sync ||
      (filter === correctionRequested && hasCorrection(item)) ||
      (filter === 'Pendientes' && item.sync !== 'Sincronizado'));
  });
  return items.length ? items.map(item => card(item)).join('') :
    `<div class="card empty stack"><h2>No hay registros</h2><p class="muted">Prueba otra búsqueda o cambia los filtros.</p>${button('Limpiar búsqueda y filtros','clear','text')}</div>`;
}
function list() {
  const recordList = route === 'records';
  const filters = recordList ? ['Todos','Pendientes','Sincronizado','Palabra','Frase'] : route === 'queue' ? ['Todos','Palabra','Frase'] : ['Todos',...outcomes];
  const label = recordList ? 'Registros' : route === 'queue' ? 'Pendientes' : 'Validados';
  return `${title(label)}${recordList ? `<div class="tint row between"><small>${owned().filter(item => item.sync !== 'Sincronizado' && canSync(item)).length} por sincronizar</small>${button('Sincronizar pendientes','tab:sync','secondary','sync')}</div>` : ''}
    ${field('Buscar registros','query',query,'type="search" placeholder="Buscar por palabra o ID"')}
    <div class="filters" aria-label="Filtros">${filters.map(value => `<button data-action="filter:${value}" aria-pressed="${filter === value}">${value}</button>`).join('')}</div>
    <div id="results" class="stack">${results()}</div>`;
}

function metadataForm(item, mode) {
  return `<form class="form card" data-form="${mode}">
    ${field('Texto en náhuatl','nahuatl',item.nahuatl,'required maxlength="140" placeholder="Ej. Tletl"')}
    ${select('Estado de la traducción','translation',['Completa','Parcial','Sin traducción'],item.translation || 'Completa')}
    <div class="stack" id="translation-fields" ${item.translation === 'Sin traducción' ? 'hidden' : ''}>${field('Traducción al español','spanish',item.spanish,'maxlength="160" placeholder="Ej. Fuego"')}</div>
    <div class="stack" id="partial-fields" ${item.translation !== 'Parcial' ? 'hidden' : ''}>${field('Palabra conocida','known',item.known,'placeholder="Ej. Kuali = Bueno"')}<small>Agrega las palabras que reconozcas.</small></div>
    ${select('Categoría','category',['Naturaleza','Saludos','Familia','Agua y elementos','Vida cotidiana','Botánica','Otra'],item.category || 'Naturaleza')}
    ${area('Notas contextuales','notes',item.notes,'maxlength="600"')}
    ${submit(mode === 'edit' ? 'Guardar cambios' : 'Continuar a grabación')}
  </form>`;
}
function captureType() {
  return `${title('Nueva Grabación','Selecciona el tipo de registro que deseas crear.')}
  <div class="stack card" role="group" aria-label="Tipo de registro">
  ${['Palabra','Frase'].map(type => button(type,'type:' + type,state.draft.type === type ? 'secondary' : '', 'records', 'aria-pressed="' + (state.draft.type === type) + '"')).join('')}</div>
  ${button('Continuar','metadata','primary','',state.draft.type ? '' : 'disabled')}`;
}
function player(item) {
  return `<div class="audio row"><div>${round('Reproducir audio','play:' + item.id,'play','primary')}</div><div class="grow">
    ${wave()}<progress data-progress="${item.id}" max="${item.duration}" value="0" aria-label="Progreso de audio"></progress>
    <div class="row between"><small data-time="${item.id}">00:00</small><small>${fmt(item.duration)}</small></div></div></div>`;
}
function takeReview(take,index) {
  return `${pill(take.status)}
    ${take.status === 'Pendiente' ? `<div class="grid">
      ${button('Marcar como correcta','decision:Correcto:' + index,'primary','check')}
      ${button('Marcar como incorrecta','decision:Incorrecto:' + index,'danger')}</div>` : ''}
    ${take.status === 'Incorrecto' && !take.correction ? button('Solicitar corrección','decision:' + correctionRequested + ':' + index,'warning') : ''}
    ${take.correction ? `<div class="stack">${pill(correctionRequested)}
      ${take.correction.reason ? `<p>${esc(take.correction.reason)}</p>` : ''}
      ${take.correction.checks.length ? `<small>${esc(take.correction.checks.join(' · '))}</small>` : ''}</div>` : ''}`;
}

function takeList(item, editable = true, review = false) {
  return (review ? reviewedTakes(item) : takesOf(item)).map((take,index) => {
    const number = index + 1;
    const key = (item.id || 'draft') + '-take-' + number;
    return `<div class="tint stack"><div class="row between"><h3>Toma ${number}</h3>
      ${editable ? round('Eliminar toma ' + number,'delete-take:' + index,'trash','danger') : ''}</div>
      ${take.audioId ? `<button type="button" class="btn${editable ? ' secondary' : ''}" data-audio-file="${esc(take.audioId)}" aria-label="Escuchar toma ${number}">${editable ? icon('play') + 'Escuchar toma ' + number : 'Cargar audio · ' + esc(take.name)}</button>` : player({...take,id:key})}
      ${review ? takeReview(take,index) : take.correction ? `<p>${esc(take.correction.reason)}</p><label>Reemplazar toma ${number}<input type="file" accept="audio/*" data-replace-take="${index}"></label>` : ''}</div>`;
  }).join('');
}

function capture() {
  const draft = state.draft;
  const count = takesOf(draft).length;
  return `<div class="stack center">${pill(draft.type + ' · ' + draft.category)}
    ${title(draft.nahuatl, 'Graba tres pronunciaciones independientes de la misma palabra o frase.')}</div>
    <div class="card stack"><label for="takes-progress">${count} de ${maxTakes} grabaciones</label>
      <progress id="takes-progress" max="${maxTakes}" value="${count}"></progress>
      ${takeList(draft)}
      ${count < maxTakes ? `
        ${recording?.phase === 'active' ? `<div class="tint stack center recording-preview">
          <strong role="status">${icon('mic')} Grabando toma ${count + 1}</strong>
          ${wave()}
        </div>${button('Detener grabación','stop-recording','danger','stop')}` :
          button(recording?.phase === 'requesting' ? 'Esperando acceso al micrófono…' :
            recording ? 'Guardando toma…' : 'Grabar toma ' + (count + 1), 'start-recording','primary','mic',
            recording ? 'disabled' : '')}
        <p class="muted">Pronuncia de forma natural y conserva las mismas condiciones de grabación.</p>`
        : button('Registrar las tres tomas','save-record','primary','check')}</div>
    ${button('Cancelar captura','cancel-capture','text')}`;
}

function cancelRecording() {
  const session = recording;
  recording = undefined;
  session?.stopPreview?.();
  if (session?.recorder?.state === 'recording') session.recorder.stop();
  session?.stream?.getTracks().forEach(track => track.stop());
}

function monitorMicrophone(stream) {
  if (!window.AudioContext || window.matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  const context = new AudioContext();
  const analyser = context.createAnalyser();
  analyser.fftSize = 512;
  const source = context.createMediaStreamSource(stream);
  source.connect(analyser);
  const samples = new Float32Array(analyser.fftSize);
  let frame;

  function update() {
    analyser.getFloatTimeDomainData(samples);
    const bars = screen.querySelectorAll('.recording-preview .wave i');
    const samplesPerBar = Math.floor(samples.length / Math.max(1,bars.length));
    bars.forEach((bar,index) => {
      const offset = index * samplesPerBar;
      let peak = 0;
      for (let sample = offset; sample < offset + samplesPerBar; sample++) {
        peak = Math.max(peak,Math.abs(samples[sample]));
      }
      bar.style.transform = `scaleY(${Math.min(1,0.18 + peak * 4)})`;
    });
    frame = requestAnimationFrame(update);
  }
  frame = requestAnimationFrame(update);
  context.resume().catch(() => {});
  return () => {
    cancelAnimationFrame(frame);
    source.disconnect();
    context.close().catch(() => {});
  };
}

async function startRecording() {
  const draft = state.draft;
  if (!inCapture() || recording || takesOf(draft).length >= maxTakes) return;
  if (!navigator.mediaDevices?.getUserMedia || !window.MediaRecorder) {
    return toast('La grabación requiere un navegador compatible y acceso al micrófono.');
  }
  const session = recording = {phase:'requesting'};
  redraw();
  try {
    const stream = await navigator.mediaDevices.getUserMedia({audio:true});
    if (recording !== session) {
      stream.getTracks().forEach(track => track.stop());
      return;
    }
    session.stream = stream;
    const recorder = session.recorder = new MediaRecorder(stream);
    const chunks = [];
    recorder.ondataavailable = event => {
      if (event.data.size) chunks.push(event.data);
    };
    recorder.onerror = () => {
      if (recording !== session) return;
      cancelRecording();
      redraw();
      toast('Se interrumpió la grabación. Intenta grabar la toma de nuevo.');
    };
    recorder.onstop = async () => {
      stream.getTracks().forEach(track => track.stop());
      if (recording !== session) return;
      session.stopPreview?.();
      session.stopPreview = undefined;
      const duration = ((session.stoppedAt ?? performance.now()) - session.startedAt) / 1000;
      session.phase = 'saving';
      redraw();
      try {
        const type = chunks[0]?.type || recorder.mimeType;
        const extension = type.split(/[\/;]/)[1];
        const file = new File(chunks, 'grabacion.' + extension, {type});
        const take = await contributions.saveAudio(file, duration);
        if (recording !== session) return;
        const takes = takesOf(draft);
        if (takes.some(other => other.audioId === take.audioId)) {
          throw new Error('Esta grabación ya corresponde a una toma. Graba otra pronunciación.');
        }
        draft.takes = [...takes,take];
        save();
      } catch (error) {
        if (recording === session) toast(error.message);
      } finally {
        if (recording === session) {
          recording = undefined;
          redraw();
          screen.querySelector('[data-action="start-recording"], [data-action="save-record"]')?.focus();
        }
      }
    };
    recorder.start();
    session.startedAt = performance.now();
    session.phase = 'active';
    try {
      session.stopPreview = monitorMicrophone(stream);
    } catch {
      // The recorder can continue if audio visualization is unavailable.
    }
    redraw();
    screen.querySelector('[data-action="stop-recording"]')?.focus();
  } catch {
    if (recording !== session) return;
    cancelRecording();
    redraw();
    toast('No se pudo iniciar la grabación. Revisa el permiso del micrófono e inténtalo de nuevo.');
  }
}

function stopRecording() {
  if (recording?.phase !== 'active') return;
  recording.stoppedAt = performance.now();
  recording.phase = 'saving';
  recording.recorder.stop();
  redraw();
}
function details() {
  const item = current();
  const expert = specialist();
  const pending = expert && needsReview(item);
  const status = expert ? reviewStatus(item) : item.status;
  return `${title(expert ? 'Revisión Lingüística' : 'Detalle de Registro')}
  <div class="tint row between"><strong>${item.id}</strong>${pill(expert ? status : item.sync)}</div>
  <div class="card stack"><h2>${!expert && takesOf(item).length === 1 ? 'Audio' : 'Tomas de audio'}</h2>
    ${expert ? `<p class="muted">${correctCount(item)} de ${maxTakes} tomas correctas</p>` : ''}
    ${item.speakerId ? `<p class="muted">Colaborador ${esc(item.speakerId)} · ${takesOf(item).length}/${maxTakes} tomas</p>` : ''}
    ${expert && !item.speakerId ? '<p class="muted">Ejemplo de revisión con audio simulado.</p>' : ''}
    ${takeList(item,false,expert)}
    ${item.syncError ? `<p class="error">${esc(item.syncError)}</p>` : ''}</div>
  <div class="card stack"><div class="row between"><h2>Información lingüística</h2>${pill(item.type)}</div>
    <div class="tint stack"><small>TRANSCRIPCIÓN EN NÁHUATL</small><h2>${esc(item.nahuatl)}</h2></div>
    <div><small>TRADUCCIÓN AL ESPAÑOL</small><p>${esc(item.spanish || 'Sin traducción')}</p></div>
    ${item.translation === 'Parcial' ? `<div class="tint mint">Traducción parcial${item.known ? ' · ' + esc(item.known) : ''}</div>` : ''}
    <div class="grid"><div class="tint"><small>Variante lingüística</small><p>${esc(item.variant)}</p></div><div class="tint"><small>Categoría</small><p>${esc(item.category)}</p></div></div>
    ${item.region ? `<div class="tint"><small>Región de residencia</small><p>${esc(item.region)}</p></div>` : ''}
    ${item.notes ? `<div class="tint"><small>Notas contextuales</small><p>${esc(item.notes)}</p></div>` : ''}
  </div>
  <div class="card stack"><h2>Metadatos del registro</h2><small>${item.id} · ${esc(status)}</small>
  ${item.history.map(event => `<div class="tint"><strong>${event.takeNumber ? `Toma ${event.takeNumber} · ` : ''}${esc(event.status)}</strong><p>${esc(event.reason)}</p>${event.checks?.length ? `<small>${esc(event.checks.join(' · '))}</small>` : ''}</div>`).join('')}</div>
  ${expert ? `<div class="card stack"><h2>Etiquetas de clasificación</h2><div class="row" style="flex-wrap:wrap">${item.tags.map((tag,index) => pending ?
    `<button class="tag" data-action="untag:${index}" aria-label="Quitar etiqueta ${esc(tag)}">${esc(tag)} ×</button>` : pill(tag)).join('')}
    ${pending ? button('Agregar etiqueta','tags','','plus') : ''}</div></div>`
    : item.sync === 'Sincronizado' ? '' : `${canSync(item) ? button(state.syncJob?.ids.includes(item.id) ? 'Sincronizando…' : 'Sincronizar registro','sync-one','primary','sync',state.syncJob ? 'disabled' : '') : '<p>Registro de demostración anterior al protocolo de tres tomas.</p>'}
    ${button('Eliminar registro local','delete','danger','',state.syncJob?.ids.includes(item.id) ? 'disabled' : '')}`}`;
}

function syncView() {
  const pending = owned().filter(item => item.sync !== 'Sincronizado' && canSync(item));
  const job = state.syncJob;
  return `${title('Sincronizar','Comparte los registros completos con el corpus de este navegador.')}
  <div class="card stack"><h2>${job ? 'Sincronización en progreso' : pending.length ? 'Registros pendientes' : 'Todo sincronizado'}</h2>
    <p>${pending.length} por sincronizar · ${owned().length - pending.length} sincronizados</p>
    ${job ? '<progress id="sync-meter" max="100" aria-label="Progreso de sincronización"></progress>' : ''}
    ${button(job ? 'Sincronizando…' : pending.some(item => item.sync === 'Error de sincronización') ? 'Reintentar sincronización' : 'Sincronizar pendientes','sync-all','primary','sync',job || !pending.length ? 'disabled' : '')}
  </div>${pending.length ? button('Ver registros pendientes','pending-records','text') : ''}${pending.map(item => card(item,false)).join('')}`;
}
function tags() {
  const options = ['Saludos','Uso cotidiano','Sustantivo','Verbo','Adjetivo','Pronombre','Partícula','Locución'];
  return `${title('Etiquetado Morfológico',current().nahuatl)}
    <div class="card stack"><h2>Etiquetas disponibles</h2>
    ${field('Buscar etiquetas','tag-query','','type="search" placeholder="Ej. Sustantivo"')}
    <small id="tag-count">${tagSelection.length} seleccionadas</small><div class="row" style="flex-wrap:wrap">
    ${options.map(tag => `<button class="tag" data-action="tag:${esc(tag)}" aria-pressed="${tagSelection.includes(tag)}">${esc(tag)}</button>`).join('')}
    </div></div>${button('Guardar etiquetas','save-tags','primary','check')}${button('Cancelar','back','text')}`;
}
function decisionView() {
  const correction = decision.status === correctionRequested;
  const item = current();
  return `${title('Decisión de Validación',correction ? 'Solicitar corrección' : 'Marcar como incorrecta')}
    <div class="tint row between"><strong>${esc(item.nahuatl)}</strong><small>${item.id} · Toma ${decision.index + 1}</small></div>
    <form class="form card" data-form="decision">
    ${correction ? `<h2>Aspectos a corregir</h2>${['Transcripción','Traducción','Calidad del audio','Etiquetado morfológico'].map(option =>
      `<label class="check"><input type="checkbox" name="checks" value="${option}">${option}</label>`).join('')}` :
      select('Motivo','category',['Audio no verificable','Inconsistencia lingüística','Registro duplicado','Otro'],'Audio no verificable')}
    ${area(correction ? 'Observaciones' : 'Describe el motivo','reason','','maxlength="600"')}<p class="error" id="decision-error" role="alert" hidden></p>
    ${submit(correction ? 'Enviar solicitud' : 'Confirmar como incorrecta')}
    ${button('Cancelar','back','text')}</form>`;
}
const views = {
  login, home, records:list, queue:list, validated:list, sync:syncView, type:captureType,
  metadata:() => `${title('Metadatos de Audio','Paso 1 de 2 · ' + state.draft.type)}${metadataForm(state.draft,'metadata')}`,
  ready:capture, captureReview:capture,
  saved:() => `<div class="card stack center">${pill('Guardado localmente')}
    ${title('Tres tomas guardadas',current().id + ' · ' + current().nahuatl)}
    <p class="muted">Tu registro está pendiente de sincronización.</p></div>
    ${button('Registrar otro audio','new','primary','mic')}${button('Ver mis registros','tab:records','secondary')}`,
  detail:details,
  edit:() => `${title('Editar metadatos',current().id)}${metadataForm(current(),'edit')}`,
  tags, decision:decisionView,
  profile:() => `${title('Perfil')}<div class="card stack"><h2>${profiles[state.role]}</h2><p>${esc(Object.keys(demoAccounts).find(address => demoAccounts[address].role === state.role && (specialist() || demoAccounts[address].id === speakerId())))}</p>
    ${specialist() ? '' : `<div><small>Variante lingüística</small><p>${esc(contributorProfile.variant)}</p></div>
      <div><small>Región de residencia</small><p>${esc(contributorProfile.region)}</p></div>`}</div>
    ${button('Cerrar sesión','signout','secondary')}${button('Reiniciar demo','reset','danger')}`
};

function stopPlayback() {
  clearInterval(playbackTimer);
  if (!playbackId) return;
  const selector = '[data-action="play:' + playbackId + '"]';
  document.querySelectorAll(selector).forEach(control => {
    control.innerHTML = icon('play');
    control.setAttribute('aria-label','Reproducir audio');
  });
  screen.querySelector('[data-progress="' + playbackId + '"]')?.closest('.audio').querySelector('.wave')?.classList.remove('moving');
  playbackId = '';
}
function play(recordId) {
  if (playbackId === recordId) return stopPlayback();
  stopPlayback();
  const [groupId, takeNumber] = recordId.split('-take-');
  const item = groupId === 'draft' ? state.draft : state.records.find(record => record.id === groupId);
  const takes = item ? (specialist() ? reviewedTakes(item) : takesOf(item)) : [];
  const audio = takes[takeNumber ? Number(takeNumber) - 1 : 0];
  if (!audio?.duration) return;
  const meter = screen.querySelector('[data-progress="' + recordId + '"]');
  const clock = screen.querySelector('[data-time="' + recordId + '"]');
  const buttons = screen.querySelectorAll('[data-action="play:' + recordId + '"]');
  const bars = meter?.closest('.audio').querySelector('.wave');
  const startAt = meter && meter.value < meter.max ? meter.value : 0;
  const started = Date.now();
  playbackId = recordId;
  buttons.forEach(control => {
    control.innerHTML = icon('pause');
    control.setAttribute('aria-label','Pausar audio');
  });
  bars?.classList.add('moving');
  const tick = () => {
    const elapsed = Math.min(audio.duration, startAt + (Date.now() - started) / 1000);
    if (meter) meter.value = elapsed;
    if (clock) clock.textContent = fmt(Math.floor(elapsed));
    if (elapsed >= audio.duration) stopPlayback();
  };
  tick();
  playbackTimer = setInterval(tick,100);
}
function persistRecording() {
  if (!canSync(state.draft)) return;
  const {variant,region} = contributorProfile;
  const record = {...state.draft, variant, region, speakerId: speakerId(),
    id: 'COL-' + crypto.randomUUID(), tags:[], history:[], status:'Pendiente',
    sync:'Sin sincronizar', owner:true, created:Date.now()};
  const duplicate = [...state.records, ...contributions.list()].some(item =>
    item.speakerId && contributions.keyFor(item) === contributions.keyFor(record));
  if (duplicate) return toast('Ya tienes un registro para esta palabra o frase en esta variante.');
  const recordId = record.id;
  state.records.unshift(record);
  state.draft = {};
  save();
  root('records');
  navigate('saved',recordId);
  toast('Tres tomas guardadas. Pendientes de sincronización.');
}
function startSync(ids) {
  ids = ids.filter(recordId => owned().some(item => item.id === recordId && canSync(item)));
  if (state.syncJob || !ids.length) return;
  state.syncJob = {ids,started:Date.now(),ends:Date.now()+3000};
  for (const item of state.records) if (ids.includes(item.id)) item.sync = 'Sincronizando';
  save();
  redraw();
  toast('Sincronizando registros…');
  monitorSync();
}
function monitorSync() {
  clearInterval(syncTimer);
  if (!state.syncJob) return;
  function tick() {
    const {ids,started,ends} = state.syncJob;
    const meter = screen.querySelector('#sync-meter');
    if (meter) meter.value = Math.max(0,Math.min(100,100*(Date.now()-started)/(ends-started)));
    if (Date.now() < ends) return;
    clearInterval(syncTimer);
    let errors = 0;
    state.records.forEach(item => {
      if (!ids.includes(item.id)) return;
      try {
        contributions.publish({...item, sync: 'Sincronizado', syncedAt: Date.now()});
        item.sync = 'Sincronizado';
        delete item.syncError;
      } catch (error) {
        item.sync = 'Error de sincronización';
        item.syncError = error.message;
        errors++;
      }
    });
    state.syncJob = null;
    save();
    if (!['edit','metadata','login','captureReview'].includes(route)) redraw();
    toast(errors ? 'Un registro no se sincronizó. Puedes reintentar.' : 'Sincronización completada.');
  }
  syncTimer = setInterval(tick,100);
  tick();
}
function canDecide(take,status) {
  if (status === correctionRequested) return take?.status === 'Incorrecto' && !take.correction;
  return ['Correcto','Incorrecto'].includes(status) && take?.status === 'Pendiente';
}
function completeDecision(reason = '', checks = []) {
  const displayed = current();
  const shared = displayed.speakerId && contributions.list().find(record => record.id === displayed.id);
  const item = shared ? {...shared, reviewTakes: shared.takes} : displayed;
  const {status,index,audioId} = decision;
  const take = reviewedTakes(item)[index];
  if (audioId && audioId !== take?.audioId) {
    refreshContributions();
    goBack();
    return toast('La toma cambió. Escucha el archivo actualizado antes de dictaminar.');
  }
  if (!canDecide(take,status)) return;
  if (status === correctionRequested) take.correction = {reason,checks};
  else take.status = status;
  const completedReview = status !== correctionRequested && reviewedTakes(item).length === maxTakes && !needsReview(item);
  item.history.push({status,takeNumber:index + 1,reason,checks,at:Date.now(),completedReview});
  if (item.speakerId) {
    try {
      contributions.publish({...item, takes: reviewedTakes(item)});
      refreshContributions();
    } catch (error) {
      refreshContributions();
      return toast(error.message);
    }
  }
  save();
  if (route === 'decision') goBack();
  else redraw(true);
  toast('Toma ' + (index + 1) + ' · ' + status);
}
function updateTags(tags) {
  const item = current();
  if (item.speakerId) {
    try {
      const shared = contributions.list().find(record => record.id === item.id);
      contributions.publish({...shared, tags});
      refreshContributions();
    } catch (error) {
      toast(error.message);
      return false;
    }
  } else {
    item.tags = tags;
  }
  save();
  return true;
}

function signout() {
  state.role = '';
  state.draft = {};
  loginEmail = '';
  save();
  root('login');
}

const actions = {
  back:goBack,
  'cancel-capture':() => modal('¿Cancelar la grabación?','Se descartará este borrador.','discard-capture','Descartar','danger'),
  'discard-capture':() => { dialog.close(); state.draft = {}; save(); root('home'); },
  tab:value => root(value), outcome:value => root('validated',value),
  clear:() => { filter = 'Todos'; query = ''; stopPlayback(); redraw(); screen.querySelector('[name=query]').focus(); },
  filter:value => { filter = value; stopPlayback(); redraw(); [...screen.querySelectorAll('[data-action^="filter:"]')].find(element => element.dataset.action === 'filter:' + value)?.focus(); },
  'search-queue':() => { root('queue'); screen.querySelector('[name=query]').focus(); },
  open:value => navigate('detail',value), play,
  'close-dialog':() => dialog.close(), dismiss:() => { notice.hidden = true; },
  fill:value => {
    screen.querySelector('[name=email]').value = value;
    screen.querySelector('[name=password]').value = 'demo';
    screen.querySelector('#login-error').hidden = true;
    screen.querySelector('[type=submit]').focus();
  },
  password:(_,control) => {
    const field = screen.querySelector('[name=password]');
    field.type = field.type === 'password' ? 'text' : 'password';
    control.setAttribute('aria-label',field.type === 'password' ? 'Mostrar contraseña' : 'Ocultar contraseña');
  },
  forgot:() => modal('Recuperar contraseña','Puedes entrar con una de las cuentas de demostración.'),
  signup:() => modal('Crear cuenta','Usa una cuenta de demostración para explorar el corpus.'),
  new:() => { state.draft = {}; save(); if (route === 'saved') root('home'); navigate('type'); },
  type:value => { state.draft.type = value; save(); redraw(); screen.querySelector('[aria-pressed=true]').focus(); },
  metadata:() => navigate('metadata'),
  'start-recording':startRecording,
  'stop-recording':stopRecording,
  'save-record':persistRecording,
  'delete-take':value => modal('¿Eliminar toma ' + (Number(value) + 1) + '?',
    'Podrás grabar otra toma para completar el grupo.', 'confirm-delete-take:' + value, 'Eliminar toma', 'danger'),
  'confirm-delete-take':value => {
    dialog.close();
    state.draft.takes = takesOf(state.draft).filter((take,index) => index !== Number(value));
    save();
    redraw(true);
    toast('Toma eliminada.');
  },
  delete:() => modal('¿Eliminar registro local?','Se quitará el registro de tu lista de demostración.','confirm-delete','Eliminar','danger'),
  'confirm-delete':() => {
    dialog.close();
    state.records = state.records.filter(item => item.id !== id);
    save();
    root('records');
    toast('Registro eliminado.');
  },
  'pending-records':() => root('records','Pendientes'),
  'sync-one':() => startSync([id]),
  'sync-all':() => startSync(owned().filter(item => item.sync !== 'Sincronizado' && canSync(item)).map(item => item.id)),
  tags:() => { tagSelection = [...current().tags]; navigate('tags'); },
  tag:(value,control) => {
    tagSelection = tagSelection.includes(value) ? tagSelection.filter(tag => tag !== value) : [...tagSelection,value];
    control.setAttribute('aria-pressed',String(tagSelection.includes(value)));
    screen.querySelector('#tag-count').textContent = tagSelection.length + ' seleccionadas';
  },
  untag:value => { if (!updateTags(current().tags.filter((_,index) => index !== Number(value)))) return; redraw(); screen.querySelector('[data-action=tags]').focus(); toast('Etiqueta eliminada.'); },
  'save-tags':() => { if (!updateTags(tagSelection)) return; goBack(); toast('Etiquetas guardadas.'); },
  decision:value => {
    const [status,takeIndex] = value.split(':');
    const index = Number(takeIndex);
    if (!canDecide(reviewedTakes(current())[index],status)) return;
    decision = {status,index,audioId:reviewedTakes(current())[index]?.audioId};
    if (status === 'Correcto') return modal('¿Marcar la toma como correcta?',current().id + ' · Toma ' + (index + 1),'approve','Confirmar');
    navigate('decision');
  },
  approve:() => { dialog.close(); completeDecision(); },
  signout,
  reset:() => modal('¿Reiniciar demo?','Se restaurarán los registros iniciales de esta demostración.','confirm-reset','Reiniciar','danger'),
  'confirm-reset':() => {
    dialog.close();
    clearInterval(syncTimer);
    state = fresh();
    signout();
    toast('Demo reiniciada.');
  }
};
document.addEventListener('click',event => {
  const control = event.target.closest('[data-action]');
  if (!control) return;
  const [action,...values] = control.dataset.action.split(':');
  actions[action](values.join(':'),control);
});
screen.addEventListener('input',event => {
  if (event.target.name === 'tag-query') {
    const term = normalize(event.target.value.trim());
    screen.querySelectorAll('[data-action^="tag:"]').forEach(control => {
      control.hidden = !normalize(control.textContent).includes(term);
    });
    return;
  }
  if (event.target.name !== 'query') return;
  query = event.target.value;
  stopPlayback();
  screen.querySelector('#results').innerHTML = results();
});
screen.addEventListener('change',event => {
  const input = event.target;
  if (input.dataset.replaceTake != null) {
    if (input.files[0]) loadTake(input);
    return;
  }
  if (event.target.name !== 'translation') return;
  screen.querySelector('#translation-fields').hidden = event.target.value === 'Sin traducción';
  screen.querySelector('#partial-fields').hidden = event.target.value !== 'Parcial';
});
screen.addEventListener('submit',event => {
  event.preventDefault();
  const form = event.target;
  const data = new FormData(form);
  const values = Object.fromEntries([...data].map(([name,value]) => [name,value.trim()]));
  if (form.dataset.form === 'login') {
    loginEmail = values.email;
    const account = demoAccounts[values.email.toLowerCase()];
    const role = account?.role;
    if (!role || (profile && role !== profile) || !values.password) {
      const error = screen.querySelector('#login-error');
      error.hidden = false;
      error.textContent = !values.email || !values.password ? 'Completa el correo y la contraseña.' : 'Usa la cuenta de demostración de este perfil.';
      form.elements[!values.email || !role || (profile && role !== profile) ? 'email' : 'password'].focus();
      return;
    }
    state.role = role;
    state.speakerId = account.id;
    refreshContributions();
    if (specialist()) prepareSpecialistRecords();
    save();
    root('home');
    return;
  }
  const required = form.querySelector('[required]');
  if (required && !values[required.name]) {
    required.setCustomValidity('Completa este campo.');
    required.addEventListener('input',() => required.setCustomValidity(''),{once:true});
    required.reportValidity();
    return;
  }
  if (form.dataset.form === 'decision') {
    const checks = data.getAll('checks');
    if (!values.category && !values.reason && !checks.length) {
      const error = form.querySelector('#decision-error');
      error.hidden = false;
      error.textContent = 'Selecciona un aspecto o agrega una observación.';
      form.querySelector('[name=checks]').focus();
      return;
    }
    completeDecision([values.category,values.reason].filter(Boolean).join(' · '),checks);
    return;
  }
  if (values.translation === 'Sin traducción') values.spanish = '';
  if (values.translation !== 'Parcial') values.known = '';
  if (form.dataset.form === 'edit') {
    Object.assign(current(),values);
    save();
    goBack();
    toast('Metadatos actualizados.');
    return;
  }
  Object.assign(state.draft,values);
  save();
  navigate(takesOf(state.draft).length ? 'captureReview' : 'ready');
});

async function loadTake(input) {
  if (uploading) return;
  const index = Number(input.dataset.replaceTake);
  const item = current();
  const original = takesOf(item)[index];
  uploading = true;
  input.disabled = true;
  try {
    const take = await contributions.saveAudio(input.files[0]);
    const takes = takesOf(item);
    if (takes.some(other => other.audioId === take.audioId)) {
      throw new Error('Ese archivo ya corresponde a una toma. Selecciona otra grabación.');
    }
    const latest = contributions.list().find(record => record.id === item.id);
    if (latest?.takes[index]?.audioId !== original.audioId || !latest.takes[index].correction) {
      throw new Error('La revisión cambió. Vuelve a abrir el registro.');
    }
    latest.takes[index] = take;
    latest.history.push({status:'Toma reemplazada',takeNumber:index + 1,at:Date.now()});
    contributions.publish(latest);
    refreshContributions();
    save();
    redraw();
  } catch (error) {
    toast(error.message);
    input.value = '';
  } finally {
    uploading = false;
    input.disabled = false;
  }
}

window.addEventListener('pagehide', cancelRecording);
window.addEventListener('storage', event => {
  if (!event.key?.startsWith(contributions.prefix)) return;
  refreshContributions();
  if (['home','records','sync','queue','validated','detail'].includes(route)) redraw();
});
refreshContributions();
if (specialist()) prepareSpecialistRecords();
redraw();
monitorSync();
