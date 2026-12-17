// FK Dependent Selects and Create Modal JavaScript

(function () {
  'use strict';

  /** Escape HTML special characters to prevent XSS in innerHTML */
  function escapeHtml(str) {
    var div = document.createElement('div');
    div.appendChild(document.createTextNode(String(str)));
    return div.innerHTML;
  }

  // Detect current language from HTML lang attribute or default to 'es'
  function getCurrentLanguage() {
    var htmlLang = document.documentElement.getAttribute('lang');
    return htmlLang ? htmlLang.split('-')[0] : 'es';
  }

  var currentLang = getCurrentLanguage();

  // Make currentLang globally accessible for onclick handlers
  window.currentLang = currentLang;

  // Initialize on DOM ready
  document.addEventListener('DOMContentLoaded', function () {
    initDependentSelects();
    initTableSelects(document);
  });

  // Helper: is this element the table-select component (vs a native <select>)?
  function isTableSelect(el) {
    return !!(el && el.classList && el.classList.contains('fk-table-select'));
  }

  // Initialize dependent select change handlers
  function initDependentSelects() {
    var dependentSelects = document.querySelectorAll(
      'select[data-fk-parent], .fk-table-select[data-fk-parent]');

    dependentSelects.forEach(function (select) {
      if (select.dataset.fkInitialized) return;
      select.dataset.fkInitialized = 'true';

      var parentField = select.getAttribute('data-fk-parent');
      var dependentFields = (select.getAttribute('data-fk-dependent-fields') || parentField || '')
        .split(',').map(function (field) { return field.trim(); }).filter(Boolean);
      var parentSelect = document.querySelector('[name="' + parentField + '"]');

      if (!parentSelect) return;

      dependentFields.forEach(function (fieldName) {
        var dependency = document.querySelector('[name="' + fieldName + '"]');
        if (!dependency) return;
        dependency.addEventListener('change', function () {
          if (parentSelect.value) {
            handleParentChange(select, parentSelect.value, dependentFields);
          }
        });
      });

      if (parentSelect.value) {
        handleParentChange(select, parentSelect.value, dependentFields);
      }
    });
  }

  // Build <option> markup for a native <select>
  function formatSelectOptions(options, currentValue) {
    return options.map(function (opt) {
      var selected = String(opt.value) === String(currentValue) ? ' selected' : '';
      var disabled = opt.disabled ? ' disabled' : '';
      return '<option value="' + escapeHtml(opt.value) + '"' + selected + disabled + '>' + escapeHtml(opt.label) + '</option>';
    }).join('');
  }

  // Table-select internals: find the menu, hidden input, and table body
  function tableSelectParts(wrap) {
    return {
      menu: wrap.querySelector('.fk-table-select-menu'),
      hidden: wrap.querySelector('input.fk-table-select-hidden'),
      tbody: wrap.querySelector('.fk-table-select-table tbody'),
      valueEl: wrap.querySelector('.fk-table-select-value'),
      toggle: wrap.querySelector('.fk-table-select-toggle')
    };
  }

  // Render thead columns from the non-selectable header option (if present)
  function tableHeaderCols(options) {
    for (var i = 0; i < (options || []).length; i++) {
      if (options[i] && options[i].header && options[i].cells) {
        return options[i].cells;
      }
    }
    return null;
  }

  function cellsFor(opt) {
    if (opt && opt.cells && opt.cells.length) {
      return opt.cells;
    }
    return opt && opt.label != null ? [opt.label] : [];
  }

  // Render option rows for the table-select (header option becomes <thead>)
  function renderTableSelect(wrap, options, currentValue) {
    var parts = tableSelectParts(wrap);
    if (!parts.menu) return;
    var sep = wrap.getAttribute('data-fk-separator') || ' — ';
    var headerCols = tableHeaderCols(options);
    var colCount = headerCols ? headerCols.length : 1;
    var thead = parts.menu.querySelector('thead');

    if (headerCols) {
      if (!thead) {
        thead = document.createElement('thead');
        parts.menu.querySelector('table').insertBefore(thead, parts.tbody);
      }
      thead.innerHTML = '<tr>' + headerCols.map(function (c) {
        return '<th class="fk-table-select-th">' + escapeHtml(c) + '</th>';
      }).join('') + '</tr>';
    } else if (thead) {
      thead.parentNode.removeChild(thead);
    }

    var html = '';
    options.forEach(function (opt) {
      if (opt && opt.header) return; // header rendered as thead
      if (String(opt.value) === '') return; // skip placeholder row (shown in trigger only)
      var cells = cellsFor(opt);
      var active = String(opt.value) === String(currentValue) ? ' active' : '';
      html += '<tr class="fk-table-select-row' + active + '" data-fk-value="' + escapeHtml(opt.value) + '" role="option">';
      cells.forEach(function (cell) {
        html += '<td>' + escapeHtml(String(cell)) + '</td>';
      });
      html += '</tr>';
    });
    parts.tbody.innerHTML = html;

    // Refresh the trigger label for the current selection
    var active = parts.menu.querySelector('tr[data-fk-value="' + escapeAttribute(currentValue) + '"]');
    if (active) {
      var cells = Array.prototype.map.call(active.querySelectorAll('td'), function (td) {
        return td.textContent;
      });
      parts.valueEl.textContent = cells.join(sep);
    } else {
      parts.valueEl.textContent = '-- Seleccionar --';
    }
  }

  function escapeAttribute(value) {
    return String(value == null ? '' : value).replace(/"/g, '&quot;');
  }

  // Initialize one table-select: open/close menu, pick rows
  function initTableSelect(wrap) {
    if (wrap.dataset.fkTableInit) return;
    wrap.dataset.fkTableInit = 'true';

    var parts = tableSelectParts(wrap);
    if (!parts.menu || !parts.toggle) return;

    parts.toggle.addEventListener('click', function (e) {
      e.stopPropagation();
      if (wrap.getAttribute('data-fk-disabled') === 'true') return;
      var isOpen = parts.menu.classList.contains('open');
      closeAllTableMenus();
      if (!isOpen) {
        parts.menu.classList.add('open');
      }
    });

    wrap.addEventListener('click', function (e) {
      var row = e.target.closest('tr[data-fk-value]');
      if (!row) return;
      var value = row.getAttribute('data-fk-value') || '';
      selectTableValue(wrap, value);
      closeAllTableMenus();
    });
  }

  function closeAllTableMenus() {
    document.querySelectorAll('.fk-table-select-menu.open').forEach(function (m) {
      m.classList.remove('open');
    });
  }

  // Initialize table-selects inside a root (document or an added modal node)
  function initTableSelects(root) {
    (root.querySelectorAll ? root.querySelectorAll('.fk-table-select') : []).forEach(initTableSelect);
  }

  // Global click closes any open menu (click outside)
  document.addEventListener('click', function () {
    closeAllTableMenus();
  });

  // Handle parent field change - reload dependent options
  function handleParentChange(childSelect, parentValue, dependentFields) {
    var entity = childSelect.getAttribute('data-fk-entity');
    var field = childSelect.getAttribute('data-fk-field');
    var optionsFn = childSelect.getAttribute('data-fk-options-fn');
    var parentField = childSelect.getAttribute('data-fk-parent');
    var fkFormFields = childSelect.getAttribute('data-fk-form-fields');
    var tableSelect = isTableSelect(childSelect);

    var showLoading = function () {
      if (tableSelect) {
        var parts = tableSelectParts(childSelect);
        parts.tbody.innerHTML = '<tr class="fk-table-select-row"><td>-- Cargando... --</td></tr>';
        childSelect.disabled = true;
      } else {
        childSelect.innerHTML = '<option value="">Cargando...</option>';
        childSelect.disabled = true;
      }
    };
    var showEmpty = function () {
      if (tableSelect) {
        renderTableSelect(childSelect, [{ value: '', label: '-- Seleccionar --' }], '');
        childSelect.disabled = true;
      } else {
        childSelect.innerHTML = '<option value="">-- Seleccionar --</option>';
        childSelect.disabled = true;
      }
    };

    if (!parentValue) {
      showEmpty();
      return;
    }

    showLoading();

    var url = '/api/fk-options?entity=' + encodeURIComponent(entity) +
      '&field=' + encodeURIComponent(field || '') +
      '&options-fn=' + encodeURIComponent(optionsFn || '') +
      '&parent-field=' + encodeURIComponent(parentField) +
      '&parent-value=' + encodeURIComponent(parentValue) +
      '&lang=' + encodeURIComponent(window.currentLang || 'es');

    (dependentFields || [parentField]).forEach(function (fieldName) {
      var dependency = document.querySelector('[name="' + fieldName + '"]');
      if (dependency && dependency.value) {
        url += '&' + encodeURIComponent(fieldName) + '=' + encodeURIComponent(dependency.value);
      }
    });

    if (fkFormFields) {
      url += '&fk-fields=' + encodeURIComponent(fkFormFields);
    }

    fetch(url, { credentials: 'same-origin' })
      .then(function (response) {
        if (!response.ok) {
          throw new Error('Request failed: ' + response.status);
        }
        return response.json();
      })
      .then(function (data) {
        var currentValue = childSelect.getAttribute('data-fk-current-value');
        if (data.ok && data.options) {
          if (tableSelect) {
            renderTableSelect(childSelect, data.options, currentValue);
          } else {
            childSelect.innerHTML = formatSelectOptions(data.options, currentValue);
          }
        } else {
          if (tableSelect) {
            renderTableSelect(childSelect, [{ value: '', label: '-- Error --' }], '');
          } else {
            childSelect.innerHTML = '<option value="">' + escapeHtml(data.error || '-- Error --') + '</option>';
          }
        }
        childSelect.disabled = false;
      })
      .catch(function (error) {
        if (tableSelect) {
          renderTableSelect(childSelect, [{ value: '', label: escapeHtml(error.message || '-- Error --') }], '');
        } else {
          childSelect.innerHTML = '<option value="">' + escapeHtml(error.message || '-- Error --') + '</option>';
        }
        childSelect.disabled = false;
      });
  }

  // Create modal HTML
  function createFkModalHtml(entity, fieldId, parentField, parentValue, fkFormFields, title) {
    var fields = fkFormFields ? fkFormFields.split(',') : [];
    var formFieldsHtml = fields.map(function (fieldName) {
      var cleanName = String(fieldName || '').trim();
      if (!cleanName) return '';

      var label = cleanName.replace(/_/g, ' ').replace(/\b\w/g, function (c) { return c.toUpperCase(); });
      return '<div class="mb-3">' +
        '<label class="form-label fw-semibold">' + escapeHtml(label) + '</label>' +
        '<input type="text" class="form-control form-control-lg" name="' + escapeHtml(cleanName) + '" placeholder="' + escapeHtml(label + '...') + '" required>' +
        '</div>';
    }).join('');

    if (!formFieldsHtml) {
      formFieldsHtml = '<div class="mb-3">' +
        '<label class="form-label fw-semibold">Nombre</label>' +
        '<input type="text" class="form-control form-control-lg" name="nombre" placeholder="Nombre..." required>' +
        '</div>';
    }

    return '<div class="modal fade" id="fkCreateModal" tabindex="-1">' +
      '<div class="modal-dialog modal-lg">' +
      '<div class="modal-content">' +
      '<div class="modal-header bg-primary text-white">' +
      '<h5 class="modal-title fw-bold">' + (title || 'Agregar Nuevo') + '</h5>' +
      '<button type="button" class="btn-close btn-close-white" data-bs-dismiss="modal"></button>' +
      '</div>' +
      '<div class="modal-body">' +
      '<div id="fkCreateError" class="alert alert-danger d-none"></div>' +
      '<form id="fkCreateForm">' +
      '<input type="hidden" name="entity" value="' + entity + '">' +
      (parentField ? '<input type="hidden" name="' + parentField + '" value="' + parentValue + '">' : '') +
      formFieldsHtml +
      '</form>' +
      '</div>' +
      '<div class="modal-footer">' +
      '<button type="button" class="btn btn-outline-secondary btn-lg fw-semibold" data-bs-dismiss="modal">Cancelar</button>' +
      '<button type="button" class="btn btn-primary btn-lg fw-bold" id="fkSaveBtn">Guardar</button>' +
      '</div>' +
      '</div>' +
      '</div>' +
      '</div>';
  }

  // Show modal
  window.showFkCreateModal = function (entity, fieldId, parentField, btn) {
    // derive actual entity from select's data attribute if available
    var selectEl = document.getElementById(fieldId);
    if (selectEl && selectEl.dataset.fkEntity) {
      entity = selectEl.dataset.fkEntity;
    }

    var parentValue = '';
    if (parentField) {
      var parentSelect = document.querySelector('[name="' + parentField + '"]');
      if (parentSelect) {
        parentValue = parentSelect.value;
      }
    }

    var fkFormFields = selectEl ? selectEl.getAttribute('data-fk-form-fields') : '';

    // Get entity configuration
    fetch('/api/fk-modal-config?entity=' + encodeURIComponent(entity) + '&lang=' + encodeURIComponent(window.currentLang || 'es'), { credentials: 'same-origin' })
      .then(function (response) { return response.json(); })
      .then(function (config) {
        if (config.ok) {
          var modalHtml;
          var modalTitle = config.title ? ('Nuevo ' + config.title) : 'Agregar Nuevo';
          if (config['form-html']) {
            modalHtml = createFkModalHtmlWithServerContent(entity, fieldId, parentField, parentValue, config['form-html'], modalTitle);
          } else if (config['form-fields']) {
            modalHtml = createFkModalHtmlWithConfig(entity, fieldId, parentField, parentValue, config['form-fields'], modalTitle);
          }
          if (modalHtml) {
            var modalContainer = document.createElement('div');
            modalContainer.innerHTML = modalHtml;
            // append the modal element directly (first child)
            var inserted = modalContainer.firstElementChild;
            document.body.appendChild(inserted);

            var modalEl = document.getElementById('fkCreateModal');
            var bsModal = new bootstrap.Modal(modalEl);
            bsModal.show();

            // Attach event listener to save button
            document.getElementById('fkSaveBtn').addEventListener('click', function () {
              submitFkCreateWithConfig(fieldId, config);
            });

            modalEl.addEventListener('hidden.bs.modal', function () {
              document.body.removeChild(modalEl);
              // Restore body.modal-open if parent modal is still visible (stacked modals fix)
              if (document.querySelector('.modal.show')) {
                document.body.classList.add('modal-open');
              }
            });
            return;
          }
        }
        createSimpleModal(entity, fieldId, parentField, parentValue);
      })
      .catch(function (error) {
        createSimpleModal(entity, fieldId, parentField, parentValue);
      });
  };

  // Select a row in a table-select: set hidden value, label, current-value, change
  function selectTableValue(wrap, value) {
    var parts = tableSelectParts(wrap);
    if (!parts.hidden) return;
    var sep = wrap.getAttribute('data-fk-separator') || ' — ';
    value = String(value == null ? '' : value);
    parts.hidden.value = value;
    wrap.setAttribute('data-fk-current-value', value);
    var row = parts.menu ? parts.menu.querySelector('tr[data-fk-value="' + escapeAttribute(value) + '"]') : null;
    if (row) {
      var cells = Array.prototype.map.call(row.querySelectorAll('td'), function (td) {
        return td.textContent;
      });
      parts.valueEl.textContent = value ? cells.join(sep) : '-- Seleccionar --';
    } else {
      parts.valueEl.textContent = value ? '-- Seleccionar --' : '-- Seleccionar --';
    }
    if (parts.menu) {
      parts.menu.querySelectorAll('tr.fk-table-select-row').forEach(function (r) {
        r.classList.toggle('active', r.getAttribute('data-fk-value') === value);
      });
    }
    var evt = new Event('change', { bubbles: true });
    parts.hidden.dispatchEvent(evt);
  }

  // Create simple modal as fallback
  function createSimpleModal(entity, fieldId, parentField, parentValue) {
    var selectEl = document.getElementById(fieldId);
    var fkFormFields = selectEl ? selectEl.getAttribute('data-fk-form-fields') : '';
    var modalHtml = createFkModalHtml(entity, fieldId, parentField, parentValue, fkFormFields);

    var modalContainer = document.createElement('div');
    modalContainer.innerHTML = modalHtml;
    document.body.appendChild(modalContainer.firstElementChild);

    var modalEl = document.getElementById('fkCreateModal');
    var bsModal = new bootstrap.Modal(modalEl);
    bsModal.show();

    // Attach event listener to save button
    document.getElementById('fkSaveBtn').addEventListener('click', function () {
      submitFkCreate(fieldId);
    });

    modalEl.addEventListener('hidden.bs.modal', function () {
      var fkModal = document.getElementById('fkCreateModal');
      if (fkModal && fkModal.parentNode) {
        fkModal.parentNode.removeChild(fkModal);
      }
      // Restore body.modal-open if parent modal is still visible (stacked modals fix)
      if (document.querySelector('.modal.show')) {
        document.body.classList.add('modal-open');
      }
    });
  }

  // Create modal HTML from server-provided form markup
  function createFkModalHtmlWithServerContent(entity, fieldId, parentField, parentValue, contentHtml, title) {
    var hiddenParentHtml = parentField ? '<input type="hidden" name="' + parentField + '" value="' + parentValue + '">' : '';
    return '<div class="modal fade" id="fkCreateModal" tabindex="-1">' +
      '<div class="modal-dialog modal-lg">' +
      '<div class="modal-content">' +
      '<div class="modal-header bg-primary text-white">' +
      '<h5 class="modal-title fw-bold">' + (title || 'Agregar Nuevo') + '</h5>' +
      '<button type="button" class="btn-close btn-close-white" data-bs-dismiss="modal"></button>' +
      '</div>' +
      '<div class="modal-body">' +
      '<div id="fkCreateError" class="alert alert-danger d-none"></div>' +
      '<form id="fkCreateForm">' +
      '<input type="hidden" name="entity" value="' + entity + '">' +
      hiddenParentHtml +
      contentHtml +
      '</form>' +
      '</div>' +
      '<div class="modal-footer">' +
      '<button type="button" class="btn btn-outline-secondary btn-lg fw-semibold" data-bs-dismiss="modal">Cancelar</button>' +
      '<button type="button" class="btn btn-primary btn-lg fw-bold" id="fkSaveBtn">Guardar</button>' +
      '</div>' +
      '</div>' +
      '</div>' +
      '</div>';
  }

  // Create modal HTML with entity configuration
  function createFkModalHtmlWithConfig(entity, fieldId, parentField, parentValue, fieldsConfig, title) {
    var formFieldsHtml = fieldsConfig.map(function (field) {
      var label = field.label || field.id.charAt(0).toUpperCase() + field.id.slice(1).replace(/_/g, ' ');
      var type = field.type || 'text';
      var placeholder = field.placeholder || (label + '...');
      var required = field.required ? 'required' : '';

      var inputHtml = '<input type="' + type + '" class="form-control form-control-lg" name="' + field.id + '" placeholder="' + placeholder + '" ' + required + '>';

      return '<div class="mb-3">' +
        '<label class="form-label fw-semibold">' + label + '</label>' +
        inputHtml +
        '</div>';
    }).join('');

    var hiddenParentHtml = parentField ? '<input type="hidden" name="' + parentField + '" value="' + parentValue + '">' : '';

    return '<div class="modal fade" id="fkCreateModal" tabindex="-1">' +
      '<div class="modal-dialog modal-lg">' +
      '<div class="modal-content">' +
      '<div class="modal-header bg-primary text-white">' +
      '<h5 class="modal-title fw-bold">' + (title || 'Agregar Nuevo') + '</h5>' +
      '<button type="button" class="btn-close btn-close-white" data-bs-dismiss="modal"></button>' +
      '</div>' +
      '<div class="modal-body">' +
      '<div id="fkCreateError" class="alert alert-danger d-none"></div>' +
      '<form id="fkCreateForm">' +
      '<input type="hidden" name="entity" value="' + entity + '">' +
      hiddenParentHtml +
      formFieldsHtml +
      '</form>' +
      '</div>' +
      '<div class="modal-footer">' +
      '<button type="button" class="btn btn-outline-secondary btn-lg fw-semibold" data-bs-dismiss="modal">Cancelar</button>' +
      '<button type="button" class="btn btn-primary btn-lg fw-bold" id="fkSaveBtn">Guardar</button>' +
      '</div>' +
      '</div>' +
      '</div>' +
      '</div>';
  }

  // Submit the form with entity configuration
  window.submitFkCreateWithConfig = function (fieldId, config) {
    var form = document.getElementById('fkCreateForm');
    var errorDiv = document.getElementById('fkCreateError');

    errorDiv.classList.add('d-none');
    errorDiv.textContent = '';

    var formData = {};
    var formElements = form.elements;
    for (var i = 0; i < formElements.length; i++) {
      var el = formElements[i];
      if (el.name) {
        // For radio buttons, only include checked ones
        if (el.type === 'radio') {
          if (el.checked) {
            formData[el.name] = el.value;
          }
        } else {
          formData[el.name] = el.value;
        }
      }
    }
    // include anti-forgery token if present on page
    var tokenEl = document.querySelector('input[name="anti-forgery-token"], input[name="__anti-forgery-token"]');
    if (tokenEl && tokenEl.name && tokenEl.value) {
      formData[tokenEl.name] = tokenEl.value;
    }

    // Validate required fields
    var hasErrors = false;
    var errorMessages = [];
    (config['form-fields'] || []).forEach(function (field) {
      if (field.required && (!formData[field.id] || formData[field.id].trim() === '')) {
        errorMessages.push((field.label || field.id) + ' es requerido');
        hasErrors = true;
      }
    });

    if (hasErrors) {
      errorDiv.textContent = errorMessages.join(', ');
      errorDiv.classList.remove('d-none');
      return;
    }

    var xhr = new XMLHttpRequest();
    xhr.open('POST', '/api/fk-create');
    xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded');

    xhr.onload = function () {
      try {
        var response = JSON.parse(xhr.responseText);

        if (response.ok) {
          var selectEl = document.getElementById(fieldId);
          if (selectEl) {
            // Always refresh the select options from the database
            var entity = selectEl.getAttribute('data-fk-entity');
            var parentField = selectEl.getAttribute('data-fk-parent');
            var fkFormFields = selectEl.getAttribute('data-fk-form-fields');
            var parentValue = '';
            var createdId = response['new-id'] != null ? String(response['new-id']) : '';

            // If not on select, look in the input-group sibling button
            if (!fkFormFields) {
              var nextButton = selectEl.nextElementSibling;
              if (nextButton && nextButton.tagName === 'BUTTON') {
                fkFormFields = nextButton.getAttribute('data-fk-form-fields');
              }
            }

            if (parentField) {
              var parentSelect = document.querySelector('[name="' + parentField + '"]');
              if (parentSelect) {
                parentValue = parentSelect.value;
              }
            }

            // Build the URL to fetch options
            var url = '/api/fk-options?entity=' + encodeURIComponent(entity) +
              '&lang=' + encodeURIComponent(window.currentLang || 'es');
            if (parentField && parentValue) {
              url += '&parent-field=' + encodeURIComponent(parentField) + '&parent-value=' + encodeURIComponent(parentValue);
            }
            if (fkFormFields) {
              url += '&fk-fields=' + encodeURIComponent(fkFormFields);
            }

            fetch(url, { cache: 'no-store', credentials: 'same-origin' })
              .then(function (resp) {
                if (!resp.ok) { throw new Error('HTTP ' + resp.status); }
                return resp.json();
              })
              .then(function (data) {
                if (data.ok && data.options) {
                  if (isTableSelect(selectEl)) {
                    // Re-render the table component and select the created record
                    renderTableSelect(selectEl, data.options, createdId);
                    selectTableValue(selectEl, createdId);
                  } else {
                    var matchedIndex = -1;
                    selectEl.innerHTML = '';
                    data.options.forEach(function (opt, idx) {
                      var option = document.createElement('option');
                      option.value = opt.value;
                      option.textContent = opt.label;
                      option.disabled = !!opt.disabled;
                      selectEl.appendChild(option);
                      if (createdId && String(opt.value) === createdId) {
                        matchedIndex = idx;
                      }
                    });

                    if (selectEl.options.length > 0) {
                      if (matchedIndex >= 0) {
                        selectEl.selectedIndex = matchedIndex;
                      } else {
                        // Backward-compatible fallback when backend does not provide new-id.
                        selectEl.selectedIndex = selectEl.options.length - 1;
                      }
                      selectEl.dispatchEvent(new Event('change', { bubbles: true }));
                    }
                  }
                } else {
                  console.warn('[FK] Options refresh failed:', data.error || 'unknown');
                }
              })
              .catch(function (err) {
                console.error('[FK] Error refreshing select options:', err);
              });
          }

          var modalEl = document.getElementById('fkCreateModal');
          var bsModal = bootstrap.Modal.getInstance(modalEl);
          bsModal.hide();

        } else {
          if (response.errors) {
            var errorMessages = Object.values(response.errors).join(', ');
            errorDiv.textContent = errorMessages;
          } else if (response.error) {
            errorDiv.textContent = response.error;
          } else {
            errorDiv.textContent = 'Error al guardar';
          }
          errorDiv.classList.remove('d-none');
        }
      } catch (e) {
        errorDiv.textContent = 'Error al procesar respuesta';
        errorDiv.classList.remove('d-none');
      }
    };

    xhr.onerror = function () {
      errorDiv.textContent = 'Error de conexión';
      errorDiv.classList.remove('d-none');
    };

    var params = 'entity=' + encodeURIComponent(formData.entity) +
      '&data=' + encodeURIComponent(JSON.stringify(formData)) +
      '&lang=' + encodeURIComponent(window.currentLang || 'es');

    // attach CSRF token as top-level form parameter if we found one
    if (tokenEl && tokenEl.name && tokenEl.value) {
      params += '&' + encodeURIComponent(tokenEl.name) + '=' + encodeURIComponent(tokenEl.value);
      // also set header for good measure (ring accepts X-CSRF-Token)
      xhr.setRequestHeader('X-CSRF-Token', tokenEl.value);
    }

    xhr.send(params);
  }

  // simple wrapper used by fallback modal so it doesn't crash if config fails
  window.submitFkCreate = function (fieldId) {
    // call the more flexible handler with an empty config
    submitFkCreateWithConfig(fieldId, { 'form-fields': [] });
  }

  // Set up MutationObserver to handle dynamically loaded forms (like in modals)
  if (typeof MutationObserver !== 'undefined') {
    var observer = new MutationObserver(function (mutations) {
      mutations.forEach(function (mutation) {
        if (mutation.addedNodes.length === 0) return;
        mutation.addedNodes.forEach(function (node) {
          if (node.nodeType === 1) { // Element node
            var dependentSelects = node.querySelectorAll ? node.querySelectorAll('select[data-fk-parent], .fk-table-select[data-fk-parent]') : [];
            if (dependentSelects.length > 0) {
              dependentSelects.forEach(function (select) {
                if (!select.dataset.fkInitialized) {
                  select.dataset.fkInitialized = 'true';
                  var parentField = select.getAttribute('data-fk-parent');
                  var parentSelect = document.querySelector('[name="' + parentField + '"]');
                  if (parentSelect) {
                    parentSelect.addEventListener('change', function () {
                      handleParentChange(select, parentSelect.value);
                    });
                    if (parentSelect.value) {
                      handleParentChange(select, parentSelect.value);
                    }
                  }
                }
              });
            }
            var tableSelects = node.querySelectorAll ? node.querySelectorAll('.fk-table-select') : [];
            tableSelects.forEach(initTableSelect);
          }
        });
      });
    });

    observer.observe(document.body, { childList: true, subtree: true });
  }

})();
