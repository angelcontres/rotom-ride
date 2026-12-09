import type { InputHTMLAttributes } from "react";
import styles from "./FormField.module.css";

interface FormFieldProps extends InputHTMLAttributes<HTMLInputElement> {
  label: string;
  error?: string;
}

/** Campo de formulario con error 422 pintado bajo el input (data-validation skill). */
export function FormField({ label, error, id, ...rest }: FormFieldProps) {
  return (
    <div className={styles.field}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        className={`${styles.input} ${error ? styles.inputInvalid : ""}`}
        aria-invalid={error ? true : undefined}
        {...rest}
      />
      {error ? <span className={styles.fieldError}>{error}</span> : null}
    </div>
  );
}
