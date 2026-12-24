
<script setup lang="ts">
import { ref, computed, onMounted } from "vue";
import {
  getHealthcareUnits,
  createHealthcareUnit,
  type HealthcareUnit
} from "../api/healthcareUnits";
import { getPatients, type Patient } from "../api/patients";

const units = ref<HealthcareUnit[]>([]);
const patients = ref<Patient[]>([]);
const search = ref("");
const loading = ref(false);
const error = ref("");
const selectedUnit = ref<HealthcareUnit | null>(null);
const selectedPatients = ref<Patient[]>([]);

const filteredUnits = computed(() => {
  const query = search.value.trim().toLowerCase();

  return units.value.filter(unit =>
    unit.name.toLowerCase().includes(query) ||
    unit.city.toLowerCase().includes(query)
  );
});

async function loadUnits() {
  loading.value = true;
  error.value = "";

  try {
    units.value = await getHealthcareUnits();
  } catch (err) {
    error.value =
      err instanceof Error ? err.message : "Failed to load units";
  } finally {
    loading.value = false;
  }
}

async function viewPatients(unit: HealthcareUnit) {
  error.value = "";

  try {
    patients.value = await getPatients();
    selectedPatients.value = patients.value.filter(
      patient => patient.healthcareUnitId === unit.id
    );
    selectedUnit.value = unit;
  } catch (err) {
    error.value =
      err instanceof Error ? err.message : "Failed to load patients";
  }
}

import { keycloak } from "../auth/keycloak";

const isAdmin = computed(() => keycloak.hasRealmRole("ADMIN"));
const showCreateForm = ref(false);
const saving = ref(false);
const createError = ref("");
const success = ref("");

const form = ref({
  name: "",
  city: "",
  organizationCode: "",
});

function closeCreateForm() {
  showCreateForm.value = false;
  createError.value = "";
  form.value = {
    name: "",
    city: "",
    organizationCode: "",
  };
}

async function submitUnit() {
  if (!isAdmin.value || saving.value) return;

  createError.value = "";
  success.value = "";

  const request = {
    name: form.value.name.trim(),
    city: form.value.city.trim(),
    organizationCode: form.value.organizationCode.trim(),
  };

  if (!request.name || !request.city || !request.organizationCode) {
    createError.value = "All fields are required.";
    return;
  }

  saving.value = true;

  try {
    const created = await createHealthcareUnit(request);

    closeCreateForm();
    search.value = "";
    success.value = `${created.name} was created successfully.`;

    await loadUnits();
  } catch (err) {
    createError.value =
      err instanceof Error ? err.message : "Failed to create healthcare unit.";
  } finally {
    saving.value = false;
  }
}

onMounted(loadUnits);
</script>

<template>
  <div class="page">
    <header class="header">
      <div>
        <h1>Healthcare Units</h1>
        <p>Manage and explore registered healthcare units.</p>
      </div>
      <div class="header-actions">
        <button
          v-if="isAdmin"
          @click="showCreateForm = !showCreateForm"
          :disabled="saving"
        >
          {{ showCreateForm ? "Hide form" : "Create healthcare unit" }}
        </button>
        <button @click="loadUnits" :disabled="loading">
        {{ loading ? "Loading..." : "Refresh" }}
      </button>
      </div>
    </header>

    <p v-if="success" class="success" role="status">
      {{ success }}
    </p>

    <section v-if="isAdmin && showCreateForm" class="card">
      <h2>Create healthcare unit</h2>

      <form class="unit-form" @submit.prevent="submitUnit">
        <label>
          Healthcare unit name
          <input
            v-model="form.name"
            required
            maxlength="150"
            placeholder="Healthcare unit name"
          />
        </label>

        <label>
          City
          <input
            v-model="form.city"
            required
            maxlength="100"
            placeholder="City"
          />
        </label>

        <label>
          Organization code
          <input
            v-model="form.organizationCode"
            required
            maxlength="50"
            placeholder="Organization code"
          />
        </label>

        <p v-if="createError" class="error" role="alert">
          {{ createError }}
        </p>

        <div class="header-actions">
          <button type="submit" :disabled="saving">
            {{ saving ? "Creating..." : "Create unit" }}
          </button>

          <button
            type="button"
            class="view"
            :disabled="saving"
            @click="closeCreateForm"
          >
            Cancel
          </button>
        </div>
      </form>
    </section>


    <div class="card">
      <div class="toolbar">
        <input
          v-model="search"
          type="search"
          placeholder="Search by name or city..."
        />
        <span>{{ filteredUnits.length }} units</span>
      </div>

      <p v-if="error" class="error">{{ error }}</p>

      <table v-if="!loading">
        <thead>
          <tr>
            <th>ID</th>
            <th>Name</th>
            <th>City</th>
            <th>Organization code</th>
            <th>Patients</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="unit in filteredUnits" :key="unit.id">
            <td>{{ unit.id }}</td>
            <td>{{ unit.name }}</td>
            <td>{{ unit.city }}</td>
            <td>{{ unit.organizationCode }}</td>
            <td>
              <button class="view" @click="viewPatients(unit)">
                View patients
              </button>
            </td>
          </tr>
        </tbody>
      </table>

      <p v-if="!loading && !error && filteredUnits.length === 0">
        No healthcare units found.
      </p>
    </div>

    <section v-if="selectedUnit" class="card">
      <div class="header">
        <h2>{{ selectedUnit.name }}</h2>
        <button @click="selectedUnit = null">Close</button>
      </div>

      <p>City: {{ selectedUnit.city }}</p>
      <p>Organization code: {{ selectedUnit.organizationCode }}</p>

      <h3>Assigned patients</h3>

      <ul v-if="selectedPatients.length">
        <li v-for="patient in selectedPatients" :key="patient.id">
          {{ patient.firstName }} {{ patient.lastName }}
        </li>
      </ul>

      <p v-else>No patients assigned to this unit.</p>
    </section>
  </div>
</template>

<style scoped>
.page {
  padding: 32px;
  font-family: Arial, sans-serif;
  color: #172033;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 28px;
}

.header h1 { margin-bottom: 8px; }
.header p { color: #64748b; }

.card {
  background: white;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  padding: 24px;
  margin-bottom: 24px;
  overflow-x: auto;
}

.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  margin-bottom: 24px;
}

input {
  width: 320px;
  max-width: 100%;
  padding: 12px;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
}

table {
  width: 100%;
  border-collapse: collapse;
  text-align: left;
}

th, td {
  padding: 14px;
  border-bottom: 1px solid #e2e8f0;
}

th { background: #f8fafc; }

button {
  background: #2563eb;
  color: white;
  border: none;
  padding: 11px 18px;
  border-radius: 8px;
  cursor: pointer;
}

.view {
  background: #e8efff;
  color: #1d4ed8;
}

.error { color: #dc2626; }

@media (max-width: 850px) {
  .page { padding: 16px; }
  .header, .toolbar { flex-wrap: wrap; }
}

.header-actions {
  display: flex;
  gap: 12px;
  flex-wrap: wrap;
}

.unit-form {
  display: grid;
  gap: 18px;
  max-width: 600px;
  margin-top: 20px;
}

.unit-form label {
  display: grid;
  gap: 8px;
  font-weight: 600;
}

.unit-form input {
  width: 100%;
  box-sizing: border-box;
}

.success {
  color: #15803d;
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  border-radius: 8px;
  padding: 14px;
}

button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

</style>
