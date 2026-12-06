import React, { useRef, useState } from "react";
import { SearchResultStatus } from "./searchUtils";

interface SearchInputProps {
  modalStatus: { all: boolean; tenant?: string };
  setSearchTerm: (term: string) => void;
  setResultStatus: (result: SearchResultStatus) => void;
}

const SearchInput: React.FC<SearchInputProps> = ({
  modalStatus,
  setSearchTerm,
  setResultStatus,
}) => {
  const inputRef = useRef<HTMLInputElement | null>(null);
  const [searchTerm, setLocalSearchTerm] = useState("");

  const handleSearchChange = (event: React.ChangeEvent<HTMLInputElement>) => {
    const term = event.target.value;
    setSearchTerm(term);
    setLocalSearchTerm(term);
    if (!term) {
      clearInput();
    }
  };
  const clearInput = () => {
    if (inputRef.current) {
      inputRef.current.value = "";
      setResultStatus({ state: "INITIAL" });
    }
  };
  return (
    <div className="search-container search-container__input-wrapper">
      <i className="fas fa-search search-container__icon" aria-hidden="true" />
      <input
        ref={inputRef}
        type="text"
        id="search-input"
        name="search-form"
        title="Search in tenants"
        onChange={handleSearchChange}
        placeholder={`Search in ${
          modalStatus.all ? "all tenants" : `this tenant: ${modalStatus.tenant}`
        }`}
        aria-label={`Search in ${
          modalStatus.all ? "all tenants" : `this tenant: ${modalStatus.tenant}`
        }`}
        className="form-control search-container__input"
        autoFocus
      />
      {searchTerm && (
        <button
          type="button"
          onClick={clearInput}
          aria-label="Clear search"
          className="search-container__clear-button"
        >
          <i className="fa-regular fa-circle-xmark" />
        </button>
      )}
    </div>
  );
};

export default SearchInput;
