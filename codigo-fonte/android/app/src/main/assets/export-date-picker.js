(() => {
  const start = document.querySelector('#exportStartDate');
  const end = document.querySelector('#exportEndDate');
  const open = document.querySelector('#exportData');
  const confirm = document.querySelector('#confirmExport');
  const dialog = document.querySelector('#exportDialog');

  if (!start || !end || !open || !confirm || !dialog) return;

  const version = document.querySelector('.about-app dd');
  if (version) version.textContent = '2.8.15';

  document.addEventListener('input', event => {
    if (event.target !== start && event.target !== end) return;
    event.stopImmediatePropagation();
    event.target.classList.remove('invalid-field');
  }, true);

  open.onclick = () => {
    const range = window.periodRange?.();
    start.value = range?.start || '';
    end.value = range?.end || '';
    start.classList.remove('invalid-field');
    end.classList.remove('invalid-field');
    dialog.showModal();
  };

  confirm.onclick = () => {
    const isValidDate = value => /^\d{4}-\d{2}-\d{2}$/.test(value);
    const invalid = !isValidDate(start.value) || !isValidDate(end.value) || start.value > end.value;
    start.classList.toggle('invalid-field', invalid);
    end.classList.toggle('invalid-field', invalid);
    if (invalid) {
      window.toast?.('Informe datas válidas.');
      return;
    }
    dialog.close();
    window.exportActivityReport?.(start.value, end.value);
  };

  const planForm = document.querySelector('#planForm');
  const nativePlanSave = planForm?.onsubmit;
  if (planForm && nativePlanSave) {
    const referenceDialog = document.createElement('dialog');
    referenceDialog.id = 'planningReferenceDialog';
    referenceDialog.innerHTML = `
      <form method="dialog">
        <div class="modal-head"><div><span class="modal-icon lime">◷</span><div><h2>Mês de vigência</h2><p>Defina o mês de vigência.</p></div></div><button type="button" class="icon-btn" data-close-planning-reference aria-label="Fechar">×</button></div>
        <label>Mês e ano de referência<input id="planningReferenceMonth" type="month" required></label>
        <p class="form-hint">Vigência do planejamento.</p>
        <div class="modal-actions"><button type="button" class="btn btn-outline" data-close-planning-reference>Cancelar</button><button type="button" class="btn btn-primary" id="confirmPlanningReference">Continuar</button></div>
      </form>`;
    document.body.append(referenceDialog);

    const referenceMonth = referenceDialog.querySelector('#planningReferenceMonth');
    const closeReference = () => referenceDialog.close();
    referenceDialog.querySelectorAll('[data-close-planning-reference]').forEach(button => {
      button.addEventListener('click', closeReference);
    });

    planForm.onsubmit = event => {
      event.preventDefault();
      const type = planForm.querySelector('[name=typeId]').value;
      const plots = planForm.querySelectorAll('[name=plotIds]:checked').length;
      if (!type) return window.toast?.('Escolha uma atividade.');
      if (!plots) return window.toast?.('Selecione um talhão.');
      let selectedPeriod = '';
      try {
        selectedPeriod = JSON.parse(localStorage.getItem('campoclaro:v1') || '{}').selectedPeriod || '';
      } catch (_) {}
      referenceMonth.value = /^\d{4}-\d{2}$/.test(selectedPeriod || '')
        ? selectedPeriod
        : window.currentPeriodKey();
      referenceDialog.showModal();
    };

    referenceDialog.querySelector('#confirmPlanningReference').onclick = () => {
      const reference = referenceMonth.value;
      if (!/^\d{4}-\d{2}$/.test(reference)) {
        window.toast?.('Informe mês e ano.');
        return;
      }
      planForm.dataset.referenceMonth = reference;
      nativePlanSave.call(planForm, { preventDefault() {}, currentTarget: planForm });
      if (referenceDialog.open) referenceDialog.close();
    };
  }
})();



