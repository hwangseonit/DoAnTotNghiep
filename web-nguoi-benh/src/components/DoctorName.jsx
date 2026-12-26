import { useEffect, useState } from 'react';
import { apiRequest } from '../services/api';

export default function DoctorName({ id, name }) {
    const [resolved, setResolved] = useState(null);
    const suppliedName = name?.trim();

    useEffect(() => {
        if (suppliedName || !Number.isInteger(id) || id <= 0) return;
        let active = true;
        apiRequest(`/doctors/${id}`, 'GET', null, false)
            .then((response) => {
                if (active) setResolved({ id, name: response?.data?.fullName });
            })
            .catch(() => {
                if (active) setResolved({ id, name: null });
            });
        return () => { active = false; };
    }, [id, suppliedName]);

    return suppliedName || (resolved?.id === id && resolved?.name) || '--';
}
