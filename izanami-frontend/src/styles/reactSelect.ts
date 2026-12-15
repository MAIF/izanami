export const customStyles: object = {
  option: (
    provided: object,
    {
      isDisabled,
      isFocused,
      isSelected,
    }: { isDisabled: boolean; isFocused: boolean; isSelected: boolean },
  ) => {
    if (isSelected) {
      return {
        ...provided,
        backgroundColor: isDisabled ? null : "var(--bg-color_level1)",
        color: "var(--color_level1)",
        ...(!isDisabled && { ":active": { backgroundColor: "var(--bg-color_level1)" } }),
      };
    } else {
      return {
        ...provided,
        cursor: isDisabled ? "not-allowed" : "pointer",
        backgroundColor: !isDisabled && isFocused ? "var(--bg-color_level2)" : null,
        color: isFocused ? "var(--color_level1)" : "inherit",
        ...(!isDisabled &&
          isFocused && { ":active": { backgroundColor: "var(--bg-color_level2)" } }),
      };
    }
  },
  indicatorSeparator: (styles: object, { isDisabled }: { isDisabled: boolean }) => {
    if (isDisabled) {
      return {
        ...styles,
        backgroundColor: "var(--bg-color_level3)",
      };
    } else {
      return styles;
    }
  },
  dropdownIndicator: (styles: object, { isDisabled }: { isDisabled: boolean }) => {
    if (isDisabled) {
      return {
        ...styles,
        color: "var(--bg-color_level3)",
      };
    } else {
      return styles;
    }
  },
  menuList: (styles: object) => ({ ...styles }),
  container: (styles: object) => ({ ...styles }),
  control: (styles: object, { isDisabled }: { isDisabled: boolean }) => ({
    ...styles,
    backgroundColor: isDisabled ? "var(--bg-color_level2)" : "var(--bg-color_level3)",
    color: "var(--color_level3)",
    border: isDisabled ? "1px solid var(--bg-color_level3)" : "none",
  }),
  input: (styles: object) => ({
    ...styles,
    color: "var(--color_level3)",
  }),
  menu: (styles: object) => ({
    ...styles,
    backgroundColor: "var(--bg-color_level3)",
    color: "var(--color_level3)",
    zIndex: 110,
    border: "1px solid #545452",
  }),
  placeholder: (styles: object, { isDisabled }: { isDisabled: boolean }) => ({
    ...styles,
    color: isDisabled ? "var(--color_level2)" : "var(--color_level3)",
    fontStyle: "italic",
  }),
  noOptionsMessage: (styles: object) => ({
    ...styles,
    color: "var(--color_level3)",
  }),
  singleValue: (provided: object, { isDisabled }: { isDisabled: boolean }) => ({
    ...provided,
    color: isDisabled ? "var(--color_level1)" : "var(--color_level3)",
    backgroundColor: null,
  }),
  multiValue: (styles: object) => {
    return {
      ...styles,
      backgroundColor: "var(--bg-color_level3)",
    };
  },
  multiValueLabel: (styles: object, { data }: any) => ({
    ...styles,
    color: data.color,
    backgroundColor: "var(--bg-color_level2)",
  }),
  multiValueRemove: (styles: object) => ({
    ...styles,
    backgroundColor: "var(--bg-color_level2)",
    ":hover": {
      backgroundColor: "#D5443F",
      color: "#FFF",
    },
  }),
};
